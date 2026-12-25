package com.melodybase.game;

import java.sql.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Only checks portable SQL behavior. MySQL plans and MySQL error codes require the real engine. */
class SqlTest {
    @Test void dailyIndexAndRowLock() throws Exception {
        String url="jdbc:h2:mem:rank;MODE=MySQL;LOCK_TIMEOUT=250";
        try (var a=DriverManager.getConnection(url); var b=DriverManager.getConnection(url);
             var first=a.createStatement(); var second=b.createStatement()) {
            String sql=Files.readString(Path.of("rank.sql"));
            for(String part:sql.split(";")) {
                String statement=part.trim();
                if(statement.startsWith("CREATE TABLE")) first.execute(statement.replace(" ENGINE=InnoDB",""));
                if(statement.startsWith("CREATE INDEX") || statement.startsWith("INSERT INTO challenge")) first.execute(statement);
            }
            first.execute("INSERT INTO daily_result VALUES (1,'2026-12-01',1,2,900,0.94,15,NOW()),(2,'2026-12-01',1,1,900,0.97,12,NOW())");
            String top=sql.split("EXPLAIN ")[1].split(";")[0];
            try (var rows=first.executeQuery(top)) {
                assertTrue(rows.next());
                assertEquals(2,rows.getLong(1));
            }
            try (var plan=first.executeQuery("EXPLAIN "+top)) {
                assertTrue(plan.next());
                assertTrue(plan.getString(1).contains("IX_DAILY_TOP"));
            }
            a.setAutoCommit(false);
            b.setAutoCommit(false);
            first.executeQuery("SELECT * FROM challenge WHERE day_id='2026-12-01' FOR UPDATE").close();
            String update="UPDATE challenge SET map_id=9 WHERE day_id='2026-12-01'";
            assertThrows(SQLTimeoutException.class,()->second.executeUpdate(update));
            a.rollback();
            assertEquals(1,second.executeUpdate(update));
            b.rollback();
            try (var rs=first.executeQuery("SELECT map_id FROM challenge")) {
                assertTrue(rs.next());
                assertEquals(1,rs.getInt(1));
            }
        }
    }
}
