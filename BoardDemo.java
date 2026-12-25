package com.melodybase.game;

import com.melodybase.game.dto.LeaderboardEntry;
import java.time.LocalDate;
import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication
@RestController
public class BoardDemo {
    private final DailyBoardCache cache;

    public BoardDemo(DailyBoardCache cache) { this.cache = cache; }

    public static void main(String[] args) { SpringApplication.run(BoardDemo.class,args); }

    @GetMapping("/daily")
    public Result daily() {
        LocalDate day = LocalDate.of(2026,12,1);
        boolean[] loaded = {false};
        List<LeaderboardEntry> board = cache.load(day, "demo", () -> 3L, () -> {
            loaded[0] = true;
            return List.of(new LeaderboardEntry(1, "青", "blue", 921000, .98, 12, "S"),
                           new LeaderboardEntry(2, "林", "forest", 921000, .95, 15, "S"),
                           new LeaderboardEntry(3, "波", "wave", 845000, .90, 10, "A"));
        });
        return new Result(day, loaded[0] ? "fixture" : "cache", board);
    }
    public record Result(LocalDate day, String source, List<LeaderboardEntry> entries) {}
}
