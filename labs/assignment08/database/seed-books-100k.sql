-- =====================================================================================
-- 向图书表插入 100,000 条模拟数据（在 seed-demo.sql 之后执行，id 从 7 开始自增）。
--
-- 纯 SQL 生成，结果可重复：第 n 本书（n = 1..100000）
--   category  = 10 个分类按 n % 10 轮转      → 每类 10,000 本
--   price     = 5.00 + ((n × 7919) mod 19500) / 100 → 5.00 ~ 199.99 元，近似均匀分布
--   isbn      = '979' + 10 位序号            → 与真实书 978 前缀不冲突，满足唯一索引
-- 用 0~9 数字表做 5 次笛卡尔积得到 10^5 个序号，不依赖递归 CTE 深度设置。
-- =====================================================================================
SET NAMES utf8mb4;
USE bookstore_assignment8_inventory;

INSERT INTO books (title, author, isbn, price, cover, category, publisher, stock, description)
SELECT
  CONCAT(ELT(1 + n % 10, '计算机科学', '文学小说', '科幻小说', '历史社科', '经济管理',
                          '少儿读物', '艺术设计', '外语学习', '哲学宗教', '医学健康'),
         ' · ',
         ELT(1 + (n DIV 10) % 8, '入门', '精要', '实战', '原理', '通识', '图解', '进阶', '手册'),
         ' 第', n, '卷'),
  CONCAT('模拟作者', LPAD(n % 5000, 4, '0')),
  CONCAT('979', LPAD(n, 10, '0')),
  5.00 + ((n * 7919) % 19500) / 100,
  NULL,
  ELT(1 + n % 10, '计算机科学', '文学小说', '科幻小说', '历史社科', '经济管理',
                  '少儿读物', '艺术设计', '外语学习', '哲学宗教', '医学健康'),
  ELT(1 + n % 6, '机械工业出版社', '人民文学出版社', '电子工业出版社', '中信出版社', '清华大学出版社', '上海译文出版社'),
  10 + (n * 37) % 491,
  CONCAT('作业8 性能测试模拟数据，序号 ', n, '。')
FROM (
  SELECT d1.d + d2.d * 10 + d3.d * 100 + d4.d * 1000 + d5.d * 10000 + 1 AS n
  FROM (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
        UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) d1
  CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
        UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) d2
  CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
        UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) d3
  CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
        UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) d4
  CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
        UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) d5
) seq
ORDER BY n;

-- 刷新索引统计信息，使 EXPLAIN 的 rows 估算基于真实分布
ANALYZE TABLE books;

SELECT COUNT(*) AS total_books,
       SUM(isbn LIKE '979%') AS mock_books,
       COUNT(DISTINCT category) AS categories
FROM books;
