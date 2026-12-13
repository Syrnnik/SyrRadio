package com.syrnnik.syrradio.net;

import com.syrnnik.syrradio.server.RadioServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

public record AddPacket(String url, Position position) {
    public static final int MAX_URL = 2048;
    private static final int MAX_URL_BYTES = 2304;

    public enum Position { NEXT, END }

    public static boolean isSupportedUrl(String url) {
        return url != null && url.length() <= MAX_URL && (url.startsWith("http://") || url.startsWith("https://"))
            && url.getBytes(StandardCharsets.UTF_8).length <= MAX_URL_BYTES;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(url, MAX_URL);
        buf.writeEnum(position);
    }

    public static AddPacket decode(FriendlyByteBuf buf) {
        return new AddPacket(buf.readUtf(MAX_URL), buf.readEnum(Position.class));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        var player = ctx.get().getSender();
        if (player != null && RadioServer.get().isCompatible(player)) {
            RadioServer.get().add(url, position, player.createCommandSourceStack());
        }
    }
}
