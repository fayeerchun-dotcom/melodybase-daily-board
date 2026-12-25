package com.melodybase.game;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.melodybase.game.dto.LeaderboardEntry;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.net.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/** Scripted RESP2 peer, deliberately not a Redis server. */
class DailyBoardCacheTest {
    private final LocalDate day = LocalDate.of(2026,12,1);
    private final List<LeaderboardEntry> expected = List.of(
        new LeaderboardEntry(1,"甲","alpha",921000,0.98,12,"S"),
        new LeaderboardEntry(2,"乙","beta",921000,0.95,15,"S"));
    private final ObjectMapper json = new ObjectMapper();

    @Test void disabledDoesNotReadVersion() {
        var cache = new DailyBoardCache(json,"",0);
        assertEquals(expected,cache.load(day,"map",()->fail("disabled"),()->expected));
    }

    @Test void missThenHitPreservesTiesAndChangesKeyOnNewSubmission() throws Exception {
        try (var server = new ServerSocket(0,5,InetAddress.getByName("127.0.0.1"));
             var pool = Executors.newSingleThreadExecutor()) {
            server.setSoTimeout(3000);
            var peer = pool.submit(()->{
                String key = "melody:daily:v1:2026-12-01:map:5";
                List<String> add;
                try (var s = server.accept()) {
                    s.setSoTimeout(2000);
                    var in = new BufferedInputStream(s.getInputStream());
                    assertEquals(List.of("ZRANGE",key,"0","49"),request(in));
                    send(s,"*0\r\n");
                    assertEquals(List.of("MULTI"),request(in));
                    assertEquals(List.of("DEL",key),request(in));
                    add=request(in);
                    assertEquals(List.of("ZADD",key,"-921000","01|"+json.writeValueAsString(expected.get(0)),
                                         "-921000","02|"+json.writeValueAsString(expected.get(1))),add);
                    assertEquals(List.of("EXPIRE",key,"60"),request(in));
                    assertEquals(List.of("EXEC"),request(in));
                    send(s,"+OK\r\n+QUEUED\r\n+QUEUED\r\n+QUEUED\r\n*3\r\n:0\r\n:2\r\n:1\r\n");
                }
                try (var s = server.accept()) {
                    s.setSoTimeout(2000);
                    assertEquals(List.of("ZRANGE",key,"0","49"),request(s.getInputStream()));
                    send(s,"*2\r\n"+bulk(add.get(3))+bulk(add.get(5)));
                }
                try (var s=server.accept()) {
                    s.setSoTimeout(2000);
                    assertEquals("melody:daily:v1:2026-12-01:map:6",request(s.getInputStream()).get(1));
                    send(s,"-ERR simulated failure\r\n");
                }
                return true;
            });
            var cache = new DailyBoardCache(json,"127.0.0.1",server.getLocalPort());
            AtomicInteger loads = new AtomicInteger();
            for (int v : List.of(5,5,6)) {
                assertEquals(expected,cache.load(day,"map",()->v,()->{loads.incrementAndGet();return expected;}));
            }
            assertTrue(peer.get(5,TimeUnit.SECONDS));
            assertEquals(2,loads.get());
        }
    }

    @Test void malformedMemberFallsBack() throws Exception {
        try (var server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));
             var pool=Executors.newSingleThreadExecutor()) {
            server.setSoTimeout(2000);
            var peer=pool.submit(()->{
                try (var s=server.accept()) {
                    s.setSoTimeout(2000);
                    request(s.getInputStream());
                    send(s,"*1\r\n"+bulk("01|broken"));
                }
                return true;
            });
            var cache=new DailyBoardCache(json,"127.0.0.1",server.getLocalPort());
            assertEquals(expected,cache.load(day,"map",()->5,()->expected));
            assertTrue(peer.get(4,TimeUnit.SECONDS));
        }
    }

    static String bulk(String x) {return "$"+x.getBytes(UTF_8).length+"\r\n"+x+"\r\n";}
    static void send(Socket s,String x) throws IOException {s.getOutputStream().write(x.getBytes(UTF_8));}
    static int length(InputStream in,int marker) throws IOException {
        assertEquals(marker,in.read());
        StringBuilder b=new StringBuilder();
        int c;
        while((c=in.read())!=13){if(c<0)throw new EOFException(); b.append((char)c);}
        assertEquals(10,in.read());
        return Integer.parseInt(b.toString());
    }
    static List<String> request(InputStream in) throws IOException {
        int n=length(in,'*');
        List<String> parts=new ArrayList<>();
        for(int i=0;i<n;i++){
            parts.add(new String(in.readNBytes(length(in,'$')),UTF_8));
            assertEquals(13,in.read()); assertEquals(10,in.read());
        }
        return parts;
    }
}
