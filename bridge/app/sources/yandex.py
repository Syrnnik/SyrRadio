"""Яндекс Музыка через неофициальную библиотеку yandex-music.

Качаем один трек по запросу, лучшее доступное mp3. Отметку о прослушивании
с реальной длительностью отправляем, только если включено YANDEX_REPORT_PLAYS.
Нужен токен аккаунта с Плюсом; правила сервиса соблюдает владелец аккаунта.
"""

from __future__ import annotations

import logging
import re
import threading
import uuid
from pathlib import Path
from urllib.parse import urlsplit

from yandex_music import Client
from yandex_music.exceptions import YandexMusicError

from .base import Candidate, Collection, Source, SourceError

log = logging.getLogger(__name__)

# music.yandex.ru/album/123/track/456, music.yandex.com/track/456 и т.п.
TRACK_URL = re.compile(r"/(?:album/(\d+)/)?track/(\d+)/?$")
ALBUM_PATH = re.compile(r"/album/(\d+)/?$")
USER_PLAYLIST_PATH = re.compile(r"/users/([\w.-]+)/playlists/(\d+)/?$")
PLAYLIST_PATH = re.compile(r"/playlists/([0-9a-fA-F-]{36})/?$")
ANY_URL = re.compile(r"^https?://music\.yandex\.[a-z]+/", re.IGNORECASE)


class YandexSource(Source):
    id = "yandex"
    name = "Яндекс Музыка"

    def __init__(self, token: str, report_plays: bool = False):
        self._token = token
        self._report_plays = report_plays
        self._client: Client | None = None
        self._lock = threading.Lock()

    def available(self) -> bool:
        return bool(self._token)

    def _api(self) -> Client:
        with self._lock:
            if self._client is None:
                try:
                    self._client = Client(self._token).init()
                except YandexMusicError as e:
                    raise SourceError(f"Яндекс Музыка не пускает: {e}") from e
            return self._client

    def matches(self, url: str) -> bool:
        return bool(ANY_URL.search(url))

    def resolve_url(self, url: str) -> Candidate:
        m = TRACK_URL.fullmatch(urlsplit(url).path)
        if not m:
            raise SourceError("Яндекс Музыка: нужна ссылка на отдельный трек", 400)
        album_id, track_id = m.group(1), m.group(2)
        key = f"{track_id}:{album_id}" if album_id else track_id
        try:
            tracks = self._api().tracks([key])
        except YandexMusicError as e:
            raise SourceError(f"Яндекс Музыка: {e}") from e
        if not tracks:
            raise SourceError("Яндекс Музыка: трек не найден", 404)
        return self._candidate(tracks[0])

    def resolve_collection(self, url: str, limit: int) -> Candidate | Collection:
        path = urlsplit(url).path
        try:
            if album_id := ALBUM_PATH.fullmatch(path):
                album = self._api().albums_with_tracks(album_id[1])
                if not album:
                    raise SourceError("Яндекс Музыка: альбом не найден", 404)
                tracks = [track for volume in (album.volumes or []) for track in volume]
                return self._collection(album.title, tracks, limit)

            if user_playlist := USER_PLAYLIST_PATH.fullmatch(path):
                playlist = self._api().users_playlists(user_playlist[2], user_id=user_playlist[1])
            elif playlist_id := PLAYLIST_PATH.fullmatch(path):
                playlist = self._api().playlist(playlist_id[1])
            else:
                return self.resolve_url(url)

            if not playlist:
                raise SourceError("Яндекс Музыка: плейлист не найден", 404)
            self._check_limit(playlist.track_count or 0, limit)
            entries = playlist.tracks or (playlist.fetch_tracks() if playlist.track_count and playlist.owner else [])
            self._check_limit(len(entries), limit)
            missing = list(dict.fromkeys(entry.track_id for entry in entries if entry.track is None))
            loaded = {str(track.id): track for track in self._api().tracks(missing)} if missing else {}
            tracks = [entry.track or loaded.get(str(entry.id)) for entry in entries]
            return self._collection(playlist.title, tracks, limit)
        except YandexMusicError as e:
            raise SourceError(f"Яндекс Музыка: {e}") from e

    def _collection(self, title, tracks, limit: int) -> Collection:
        self._check_limit(len(tracks), limit)
        candidates = [self._candidate(track) for track in tracks if track and track.available]
        return Collection(title or self.name, candidates, len(tracks) - len(candidates))

    @staticmethod
    def _check_limit(count: int, limit: int) -> None:
        if count > limit:
            raise SourceError(f"Максимум {limit} треков в альбоме или плейлисте", 400)

    def search(self, query: str) -> Candidate:
        try:
            result = self._api().search(query, type_="track")
        except YandexMusicError as e:
            raise SourceError(f"Яндекс Музыка: {e}") from e
        if not result or not result.tracks or not result.tracks.results:
            raise SourceError(f"Яндекс Музыка: ничего не нашлось по «{query}»", 404)
        return self._candidate(result.tracks.results[0])

    def _candidate(self, track) -> Candidate:
        if not track.available:
            raise SourceError(f"Яндекс Музыка: «{track.title}» недоступен для прослушивания", 404)
        album_id = track.albums[0].id if track.albums else None
        title = track.title + (f" ({track.version})" if track.version else "")
        artist = ", ".join(a.name for a in track.artists if a.name) or "—"
        page = (
            f"https://music.yandex.ru/album/{album_id}/track/{track.id}"
            if album_id
            else f"https://music.yandex.ru/track/{track.id}"
        )
        return Candidate(
            source=self.id,
            native_id=str(track.id),
            title=title,
            artist=artist,
            duration_ms=int(track.duration_ms or 0),
            page_url=page,
            extra={"album_id": album_id},
        )

    def download(self, cand: Candidate, dest_dir: Path) -> Path:
        api = self._api()
        try:
            track = api.tracks([cand.native_id])[0]
            infos = [i for i in track.get_download_info() if i.codec == "mp3"]
            if not infos:
                raise SourceError("Яндекс Музыка: нет mp3 для этого трека", retry=False)
            best = max(infos, key=lambda i: i.bitrate_in_kbps)
            if best.preview:
                # Без подписки отдают только 30 секунд — такой трек не нужен.
                raise SourceError("Яндекс Музыка отдаёт только отрывок: проверь подписку на аккаунте", retry=False)
            path = dest_dir / "source.mp3"
            best.download(str(path))
            return path
        except YandexMusicError as e:
            raise SourceError(f"Яндекс Музыка: {e}") from e

    def report_played(self, cand: Candidate, seconds: float) -> None:
        album_id = cand.extra.get("album_id")
        if not self._report_plays or not album_id:
            return
        try:
            self._api().play_audio(
                track_id=cand.native_id,
                from_="desktop_win-search-track-default",
                album_id=album_id,
                play_id=str(uuid.uuid4()),
                track_length_seconds=int(cand.duration_ms / 1000),
                total_played_seconds=seconds,
                end_position_seconds=seconds,
            )
        except Exception:  # отметка — не повод ронять запрос
            log.warning("play_audio для %s не прошёл", cand.native_id, exc_info=True)
