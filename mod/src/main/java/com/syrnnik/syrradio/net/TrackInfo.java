package com.syrnnik.syrradio.net;

import net.minecraft.network.FriendlyByteBuf;

/** Трек в списке так, как его видит клиент. */
public record TrackInfo(
    int id,
    String url,
    String title,
    String artist,
    String source,
    long durationMs,
    String requestedBy,
    Status status
) {
    // Вместе с ограничением длины ссылки это удерживает весь StatePacket в пределах 1 МиБ.
    private static final int MAX_LABEL = 192;

    /** Готовность файла на сервере. */
    public enum Status { QUEUED, PREPARING, READY, FAILED }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeUtf(AddPacket.isSupportedUrl(url) ? url : "", AddPacket.MAX_URL);
        buf.writeUtf(shorten(title, MAX_LABEL), MAX_LABEL);
        buf.writeUtf(shorten(artist, MAX_LABEL), MAX_LABEL);
        buf.writeUtf(shorten(source, 64), 64);
        buf.writeVarLong(durationMs);
        buf.writeUtf(shorten(requestedBy, 64), 64);
        buf.writeEnum(status);
    }

    public static TrackInfo decode(FriendlyByteBuf buf) {
        return new TrackInfo(
            buf.readVarInt(),
            buf.readUtf(AddPacket.MAX_URL),
            buf.readUtf(MAX_LABEL),
            buf.readUtf(MAX_LABEL),
            buf.readUtf(64),
            buf.readVarLong(),
            buf.readUtf(64),
            buf.readEnum(Status.class));
    }

    private static String shorten(String text, int limit) {
        if (text.length() <= limit) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
        return text.substring(0, end);
    }

    public String displayName() {
        return artist.isBlank() || artist.equals("—") ? title : artist + " — " + title;
    }
}
