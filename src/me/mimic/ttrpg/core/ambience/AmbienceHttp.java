package me.mimic.ttrpg.core.ambience;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import me.mimic.ttrpg.TTRPG;
import org.bukkit.Bukkit;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

// Serves the resource pack on the game's own port, so no other port has to be opened (or tunnelled, e.g.
// with playit): a handler is put first on each new connection to the server, and looks at its first bytes.
// A web request ("GET /... HTTP/1.1") gets the pack and is closed; anything else (the game) goes on to the
// server as if nothing happened, and the handler steps aside. A PROXY protocol header (from a proxy or a
// tunnel) is looked past.
final class AmbienceHttp {

    private static final String ACCEPT = "mimic_ambience_accept", SNIFF = "mimic_ambience_http";
    // The longest a web request's head may be, and the most bytes looked at before deciding.
    private static final int MAX_HEAD = 8192;

    private static final List<Channel> listening = new ArrayList<>();
    private static Supplier<byte[]> pack;

    private AmbienceHttp() {}

    // Starts serving `pack` on the game's port. False if the server's connections can't be reached.
    static synchronized boolean start(Supplier<byte[]> pack) {
        stop();
        AmbienceHttp.pack = pack;
        try {
            for(ChannelFuture future : serverChannels()) {
                Channel channel = future.channel();
                channel.pipeline().addFirst(ACCEPT, new Accept());
                listening.add(channel);
            }
        }
        catch(Exception | LinkageError e) {
            TTRPG.getInstance().getLogger().warning("Could not serve the ambience resource pack on the game's port: " + e);
            stop();
            return false;
        }
        return !listening.isEmpty();
    }

    static synchronized void stop() {
        for(Channel channel : listening) {
            try {
                if(channel.pipeline().get(ACCEPT) != null)
                    channel.pipeline().remove(ACCEPT);
            }
            catch(Exception ignored) {}
        }
        listening.clear();
    }

    // The server's listening channels: CraftServer.getServer() (the Minecraft server), its connection
    // listener, and in it the list of ChannelFuture. Found by their types, not their names.
    private static List<ChannelFuture> serverChannels() throws ReflectiveOperationException {
        Object craftServer = Bukkit.getServer();
        Object server = craftServer.getClass().getMethod("getServer").invoke(craftServer);
        Object connection = null;
        for(Class<?> type = server.getClass(); type != null && connection == null; type = type.getSuperclass()) {
            for(Method method : type.getDeclaredMethods()) {
                if(method.getParameterCount() == 0 && method.getReturnType().getSimpleName().contains("ServerConnection")) {
                    method.setAccessible(true);
                    connection = method.invoke(server);
                    break;
                }
            }
        }
        if(connection == null)
            throw new NoSuchMethodException("the server's connection listener");
        for(Field field : connection.getClass().getDeclaredFields()) {
            if(!List.class.isAssignableFrom(field.getType()))
                continue;
            field.setAccessible(true);
            List<?> list = (List<?>) field.get(connection);
            if(list == null || list.isEmpty() || !(list.getFirst() instanceof ChannelFuture))
                continue;
            List<ChannelFuture> futures = new ArrayList<>();
            synchronized(list) {
                for(Object o : list)
                    futures.add((ChannelFuture) o);
            }
            return futures;
        }
        throw new NoSuchFieldException("the server's listening channels");
    }

    // On the listening channel: each new connection gets a Sniff first.
    @ChannelHandler.Sharable
    private static final class Accept extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if(msg instanceof Channel child)
                child.pipeline().addFirst(SNIFF, new Sniff());
            ctx.fireChannelRead(msg);
        }
    }

    // On a new connection: a web request, or the game.
    private static final class Sniff extends ChannelInboundHandlerAdapter {
        private ByteBuf received;

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if(!(msg instanceof ByteBuf bytes)) {
                passOn(ctx, msg);
                return;
            }
            if(received == null)
                received = ctx.alloc().buffer();
            received.writeBytes(bytes);
            bytes.release();

            byte[] seen = new byte[Math.min(received.readableBytes(), MAX_HEAD)];
            received.getBytes(received.readerIndex(), seen);
            switch(kind(seen)) {
                case WAIT -> {}
                case GAME -> {
                    ByteBuf all = received;
                    received = null;
                    passOn(ctx, all);
                }
                case WEB -> {
                    received.release();
                    received = null;
                    answer(ctx, new String(seen, StandardCharsets.ISO_8859_1));
                }
            }
        }

        private void passOn(ChannelHandlerContext ctx, Object msg) {
            ctx.pipeline().remove(this);
            ctx.fireChannelRead(msg);
        }

        @Override
        public void handlerRemoved(ChannelHandlerContext ctx) {
            if(received != null) {
                received.release();
                received = null;
            }
        }
    }

    enum Kind { WAIT, GAME, WEB }

    // What the first bytes of a connection are: a web request (once its head is whole), the game, or not
    // enough yet to say.
    static Kind kind(byte[] seen) {
        int start = proxyHeader(seen);
        if(start < 0)
            return (seen.length >= MAX_HEAD) ? Kind.GAME : Kind.WAIT;
        int left = seen.length - start;
        String method = "GET ";
        for(int i = 0; i < Math.min(left, method.length()); i++)
            if(seen[start + i] != method.charAt(i))
                return Kind.GAME;
        if(left < method.length())
            return Kind.WAIT;
        // The whole head of the request: up to an empty line.
        for(int i = start; i + 3 < seen.length; i++)
            if(seen[i] == '\r' && seen[i + 1] == '\n' && seen[i + 2] == '\r' && seen[i + 3] == '\n')
                return Kind.WEB;
        return (seen.length >= MAX_HEAD) ? Kind.GAME : Kind.WAIT;
    }

    private static final byte[] PROXY_V2 = { 0x0D, 0x0A, 0x0D, 0x0A, 0x00, 0x0D, 0x0A, 0x51, 0x55, 0x49, 0x54, 0x0A };

    // Where the connection's own bytes start, after a PROXY protocol header if any; -1 if that header isn't
    // whole yet.
    static int proxyHeader(byte[] seen) {
        if(startsWith(seen, "PROXY ".getBytes(StandardCharsets.US_ASCII))) {
            for(int i = 0; i + 1 < seen.length; i++)
                if(seen[i] == '\r' && seen[i + 1] == '\n')
                    return i + 2;
            return -1;
        }
        if(seen.length > 0 && seen[0] == PROXY_V2[0]) {
            for(int i = 0; i < PROXY_V2.length; i++) {
                if(i >= seen.length)
                    return -1;
                if(seen[i] != PROXY_V2[i])
                    return 0;
            }
            if(seen.length < 16)
                return -1;
            int length = ((seen[14] & 0xFF) << 8) | (seen[15] & 0xFF);
            return (seen.length < 16 + length) ? -1 : 16 + length;
        }
        if(seen.length > 0 && seen[0] == 'P' && "PROXY ".startsWith(new String(seen, 0, Math.min(seen.length, 6), StandardCharsets.US_ASCII)))
            return -1;
        return 0;
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        if(bytes.length < prefix.length)
            return false;
        for(int i = 0; i < prefix.length; i++)
            if(bytes[i] != prefix[i])
                return false;
        return true;
    }

    // The pack for a request whose path ends with ".zip", else "not found"; then the connection is closed.
    private static void answer(ChannelHandlerContext ctx, String head) {
        String line = head.substring(head.indexOf("GET ") + 4);
        String path = line.contains(" ") ? line.substring(0, line.indexOf(' ')) : line;
        if(path.contains("?"))
            path = path.substring(0, path.indexOf('?'));
        byte[] body = (pack == null) ? null : pack.get();
        ByteBuf response;
        if(body == null || !path.endsWith(".zip"))
            response = Unpooled.copiedBuffer("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n", StandardCharsets.US_ASCII);
        else {
            byte[] headers = ("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Length: " + body.length
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
            response = Unpooled.wrappedBuffer(headers, body);
        }
        ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
    }
}
