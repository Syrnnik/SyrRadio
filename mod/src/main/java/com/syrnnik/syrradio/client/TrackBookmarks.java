package com.syrnnik.syrradio.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.syrnnik.syrradio.SyrRadio;
import com.syrnnik.syrradio.net.AddPacket;
import com.syrnnik.syrradio.net.TrackInfo;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Закладки общие для серверов в одной клиентской сборке. */
final class TrackBookmarks {
    record Bookmark(String url, String title, String source) {
        boolean valid() {
            return AddPacket.isSupportedUrl(url) && title != null && source != null;
        }
    }

    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path path = FMLPaths.CONFIGDIR.get().resolve("syrradio-bookmarks.json");
    private List<Bookmark> bookmarks = List.of();
    private boolean readable = true;

    TrackBookmarks() {
        if (Files.notExists(path)) {
            return;
        }
        try (var reader = Files.newBufferedReader(path)) {
            Bookmark[] saved = JSON.fromJson(reader, Bookmark[].class);
            if (saved != null) {
                bookmarks = Arrays.stream(saved).filter(b -> b != null && b.valid()).toList();
            }
        } catch (IOException | JsonParseException e) {
            readable = false;
            SyrRadio.LOG.warn("SyrRadio: не удалось прочитать закладки", e);
        }
    }

    List<Bookmark> entries() {
        return bookmarks;
    }

    List<Bookmark> search(String query) {
        String text = query.strip().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return bookmarks;
        }
        // title хранит displayName() вместе с исполнителем.
        String[] words = text.split("\\s+");
        return bookmarks.stream().filter(b -> {
            String name = b.title().toLowerCase(Locale.ROOT);
            return Arrays.stream(words).allMatch(name::contains);
        }).toList();
    }

    boolean contains(String url) {
        return bookmarks.stream().anyMatch(b -> b.url().equals(url));
    }

    boolean add(TrackInfo track) {
        Bookmark bookmark = new Bookmark(track.url(), track.displayName(), track.source());
        if (!bookmark.valid()) {
            return false;
        }
        List<Bookmark> updated = new ArrayList<>(bookmarks);
        updated.add(bookmark);
        return save(updated);
    }

    boolean remove(String url) {
        return save(bookmarks.stream().filter(b -> !b.url().equals(url)).toList());
    }

    private boolean save(List<Bookmark> updated) {
        if (!readable) {
            return false;
        }
        try {
            Files.createDirectories(path.getParent());
            Path tmp = Files.createTempFile(path.getParent(), "syrradio-bookmarks-", ".tmp");
            try {
                Files.writeString(tmp, JSON.toJson(updated));
                try {
                    Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
            bookmarks = List.copyOf(updated);
            return true;
        } catch (IOException e) {
            SyrRadio.LOG.warn("SyrRadio: не удалось сохранить закладки", e);
            return false;
        }
    }
}
