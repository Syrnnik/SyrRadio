"""Площадки через yt-dlp: YouTube, SoundCloud и любые ссылки, которые он понимает.

Трек всегда скачивается целиком до проигрывания, поэтому обрывы потока и
протухшие ссылки до игроков не доходят.
"""

from __future__ import annotations

import logging
import re
from pathlib import Path

import yt_dlp

from .base import Candidate, Collection, Source, SourceError, is_url

log = logging.getLogger(__name__)


class _Quiet:
    def debug(self, msg):
        pass

    def info(self, msg):
        pass

    def warning(self, msg):
        log.info("yt-dlp: %s", msg)

    def error(self, msg):
        log.warning("yt-dlp: %s", msg)


class YtDlpSource(Source):
    def __init__(
        self,
        id: str,
        name: str,
        proxy: str = "",
        search_prefix: str | None = None,
        url_patterns: list[str] | None = None,
        uploader_is_artist: bool = True,
    ):
        self.id = id
        # Можно ли считать того, кто загрузил, исполнителем. На SoundCloud и
        # Bandcamp — да. На YouTube это название канала («King Gnu official
        # YouTube channel», перезаливы вроде «TheAnimeMen»), а исполнитель
        # обычно и так стоит в названии ролика.
        self._uploader_is_artist = uploader_is_artist
        self.name = name
        self._proxy = proxy
        self._search_prefix = search_prefix
        self.searchable = search_prefix is not None
        self._patterns = [re.compile(p, re.IGNORECASE) for p in (url_patterns or [])]

    def _opts(self, **extra) -> dict:
        opts = {
            "format": "bestaudio/best",
            "noplaylist": True,
            "quiet": True,
            "no_warnings": True,
            "logger": _Quiet(),
            "socket_timeout": 20,
            "retries": 3,
        }
        if self._proxy:
            opts["proxy"] = self._proxy
        opts.update(extra)
        return opts

    def matches(self, url: str) -> bool:
        # Без шаблонов площадка ловит любую ссылку — это запасной вариант.
        return not self._patterns or any(p.search(url) for p in self._patterns)

    def _extract(self, target: str, **opts) -> dict:
        try:
            with yt_dlp.YoutubeDL(self._opts(**opts)) as ydl:
                info = ydl.extract_info(target, download=False)
        except yt_dlp.utils.DownloadError as e:
            raise SourceError(f"{self.name}: {_short(e)}") from e
        if info is None:
            raise SourceError(f"{self.name}: ничего не нашлось", 404)
        return info

    def resolve_url(self, url: str) -> Candidate:
        info = self._extract(url, extract_flat="in_playlist", playlistend=1)
        if "entries" in info:
            raise SourceError(f"{self.name}: нужна ссылка на отдельный трек", 400)
        return self._candidate(info)

    def resolve_collection(self, url: str, limit: int) -> Candidate | Collection:
        # noplaylist сохраняет режим одного трека для YouTube watch?v=…&list=… .
        info = self._extract(url, extract_flat="in_playlist", playlistend=limit + 1)
        if "entries" not in info:
            return self._candidate(info)
        entries = list(info.get("entries") or [])
        if max(len(entries), info.get("playlist_count") or 0) > limit:
            raise SourceError(f"Максимум {limit} треков в альбоме или плейлисте", 400)

        tracks = []
        for entry in entries:
            if not entry or entry.get("is_live") or entry.get("availability") in {"private", "needs_auth"}:
                continue
            candidate = self._candidate(entry, entry.get("webpage_url") or entry.get("url") or "")
            if candidate.page_url and is_url(candidate.page_url):
                tracks.append(candidate)
        return Collection(info.get("title") or self.name, tracks, len(entries) - len(tracks))

    def search(self, query: str) -> Candidate:
        if not self._search_prefix:
            return super().search(query)
        info = self._extract(f"{self._search_prefix}1:{query}")
        track = next((e for e in (info.get("entries") or []) if e), None) if "entries" in info else info
        if track is None:
            raise SourceError(f"{self.name}: ничего не нашлось", 404)
        return self._candidate(track)

    def _candidate(self, info: dict, url: str | None = None) -> Candidate:
        if info.get("is_live"):
            raise SourceError(f"{self.name}: прямые эфиры не поддерживаются", 400)
        title = (info.get("track") or info.get("title") or "Без названия").strip()
        artist = info.get("artist") or info.get("creator")
        if not artist and self._uploader_is_artist:
            artist = info.get("uploader")
        artist = (artist or "").strip()
        # Исполнитель часто повторяется в названии: «C418 - Sweden».
        # Без этого вышло бы «C418 — C418 - Sweden».
        for sep in (" - ", " — ", " – "):
            prefix = artist + sep
            if artist and title.lower().startswith(prefix.lower()):
                title = title[len(prefix):]
                break
        if url is None:
            url = info.get("webpage_url") or info.get("original_url") or info.get("url") or ""
        return Candidate(
            source=self.id,
            native_id=str(info.get("id") or url),
            title=title,
            artist=artist,
            duration_ms=int((info.get("duration") or 0) * 1000),
            page_url=url,
        )

    def download(self, cand: Candidate, dest_dir: Path) -> Path:
        opts = self._opts(outtmpl=str(dest_dir / "source.%(ext)s"))
        try:
            with yt_dlp.YoutubeDL(opts) as ydl:
                info = ydl.extract_info(cand.page_url, download=True)
                if info and info.get("_type") == "playlist":
                    info = next(e for e in info["entries"] if e)
                downloads = (info or {}).get("requested_downloads") or []
                path = Path(downloads[0]["filepath"]) if downloads else Path(ydl.prepare_filename(info))
        except yt_dlp.utils.DownloadError as e:
            raise SourceError(f"{self.name}: {_short(e)}") from e
        if not path.exists():
            raise SourceError(f"{self.name}: файл не скачался")
        return path


def _short(e: Exception) -> str:
    text = str(e).replace("ERROR: ", "").strip()
    return text.splitlines()[0][:200] if text else "ошибка загрузки"
