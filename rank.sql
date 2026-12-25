CREATE DATABASE lab;
USE lab;
SELECT VERSION();
CREATE TABLE challenge(day_id DATE PRIMARY KEY, map_id INT NOT NULL) ENGINE=InnoDB;
INSERT INTO challenge VALUES ('2026-12-01',1);
CREATE TABLE daily_result (
  id BIGINT PRIMARY KEY, day_id DATE NOT NULL, map_id INT NOT NULL,
  user_id INT NOT NULL, score INT NOT NULL, accuracy DECIMAL(6,5) NOT NULL,
  combo INT NOT NULL, created_at DATETIME NOT NULL,
  UNIQUE KEY once_per_day (user_id, day_id)
) ENGINE=InnoDB;
SET SESSION cte_max_recursion_depth = 10001;
INSERT INTO daily_result
WITH RECURSIVE numbers(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM numbers WHERE n<10000)
SELECT n, DATE_ADD('2026-12-01', INTERVAL (n % 10) DAY),1,n,(n*379)%1000000,
       (n%97)/100,n%200,DATE_ADD('2026-12-01', INTERVAL n SECOND) FROM numbers;
SELECT COUNT(*) FROM daily_result;
EXPLAIN SELECT id,score FROM daily_result WHERE day_id='2026-12-01' AND map_id=1
ORDER BY score DESC,accuracy DESC,combo DESC,created_at,id LIMIT 50;
CREATE INDEX ix_daily_top ON daily_result(day_id,map_id,score DESC,accuracy DESC,combo DESC,created_at,id);
ANALYZE TABLE daily_result;
EXPLAIN SELECT id,score FROM daily_result WHERE day_id='2026-12-01' AND map_id=1
ORDER BY score DESC,accuracy DESC,combo DESC,created_at,id LIMIT 50;
