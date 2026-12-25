package com.melodybase.game;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.melodybase.game.dto.LeaderboardEntry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.LocalDate;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Optional read-through projection. Database rows and submission rules stay authoritative. */
@Component
final class DailyBoardCache {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DailyBoardCache.class);
    private final ObjectMapper mapper;
    private final String host;
    private final int port;

    DailyBoardCache(ObjectMapper mapper, @Value("${board.redis.host:}") String host,
                    @Value("${board.redis.port:6379}") int port) {
        this.mapper = mapper;
        this.host = host;
        this.port = port;
    }

    List<LeaderboardEntry> load(LocalDate day, String map, LongSupplier version,
                                Supplier<List<LeaderboardEntry>> db) {
        if (host.isBlank()) return db.get();
        long latest = version.getAsLong();
        if (latest == 0L) return db.get();
        // Entries are append-only under the daily challenge lock. A new ID selects another snapshot.
        String key = "melody:daily:v1:" + day + ":" + map + ":" + latest;
        List<LeaderboardEntry> fresh = null;
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(host, port), 250);
            sock.setSoTimeout(350);
            var in = new BufferedInputStream(sock.getInputStream());
            var out = new BufferedOutputStream(sock.getOutputStream());
            command(out, List.of("ZRANGE", key, "0", "49"));
            out.flush();
            List<LeaderboardEntry> hit = read(in);
            if (!hit.isEmpty()) return hit;
            fresh = db.get();
            if (!fresh.isEmpty()) store(out, in, key, fresh);
        } catch (IOException ex) {
            log.debug("Daily board cache unavailable: {}", ex.getMessage());
        }
        return fresh != null ? fresh : db.get();
    }

    private void store(OutputStream out, InputStream in, String key, List<LeaderboardEntry> rows)
            throws IOException {
        List<String> args = new ArrayList<>(List.of("ZADD",key));
        for (var row : rows) {
            // Ascending negative scores, then zero-padded database rank preserves all tie breakers.
            args.add(String.valueOf(-row.score()));
            args.add(String.format(Locale.ROOT, "%02d|",row.rank()) + mapper.writeValueAsString(row));
        }
        command(out,List.of("MULTI"));
        command(out,List.of("DEL",key));
        command(out,args);
        command(out,List.of("EXPIRE",key,"60"));
        command(out,List.of("EXEC"));
        out.flush();
        for (String expected : List.of("+OK","+QUEUED","+QUEUED","+QUEUED","*3")) {
            if (!expected.equals(line(in))) throw new IOException("Redis transaction rejected");
        }
        String deleted = line(in);
        if (!(deleted.equals(":0") || deleted.equals(":1")) ||
                !line(in).equals(":" + rows.size()) || !line(in).equals(":1"))
            throw new IOException("Redis snapshot not saved");
    }

    private List<LeaderboardEntry> read(InputStream in) throws IOException {
        int count = size(in,'*',50);
        List<LeaderboardEntry> rows = new ArrayList<>();
        for (int rank=1;rank<=count;rank++) {
            int len = size(in,'$',8192);
            byte[] bytes = in.readNBytes(len);
            if (len < 4 || bytes.length != len || in.read() != 13 || in.read() != 10)
                throw new IOException("Truncated member");
            String member = new String(bytes, UTF_8);
            if (!member.startsWith(String.format(Locale.ROOT,"%02d|",rank)))
                throw new IOException("Inconsistent rank");
            var entry = mapper.readValue(member.substring(3), LeaderboardEntry.class);
            if (entry == null || entry.rank()!=rank || entry.username()==null || entry.nickname()==null)
                throw new IOException("Invalid record");
            rows.add(entry);
        }
        return rows;
    }

    // Small RESP2 subset for an isolated local demo. No auth, TLS, clustering or connection pool.
    private static void command(OutputStream out, List<String> parts) throws IOException {
        out.write(("*"+parts.size()+"\r\n").getBytes(UTF_8));
        for (String part : parts) {
            byte[] raw = part.getBytes(UTF_8);
            out.write(("$"+raw.length+"\r\n").getBytes(UTF_8));
            out.write(raw);
            out.write(13);
            out.write(10);
        }
    }

    private static int size(InputStream in, char prefix, int max) throws IOException {
        String s = line(in);
        if (!s.startsWith(String.valueOf(prefix)) || !s.substring(1).matches("[0-9]{1,5}"))
            throw new IOException("Bad Redis reply");
        int n = Integer.parseInt(s.substring(1));
        if (n > max) throw new IOException("Redis reply too large");
        return n;
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int i=0;i<128;i++) {
            int c = in.read();
            if (c < 0) throw new EOFException();
            if (c==13 && in.read()==10) return b.toString();
            b.append((char)c);
        }
        throw new IOException("Redis reply line too long");
    }
}
