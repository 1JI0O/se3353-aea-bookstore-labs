-- =====================================================================================
-- 作业8：复合索引 idx_books_category_price (category, price) 的 EXPLAIN 分析
-- 用法：mysql -t --default-character-set=utf8mb4 -uroot -p < database/explain-category-price.sql
-- 结果解读见 ../评分标准完成情况.md 第 D、E 节；实测输出保存在 docs/evidence/explain-output.txt
-- =====================================================================================
SET NAMES utf8mb4;
USE bookstore_assignment8_inventory;

-- 0. 数据量与索引定义
SELECT COUNT(*) AS total_books, COUNT(DISTINCT category) AS categories FROM books;
SHOW INDEX FROM books WHERE Key_name = 'idx_books_category_price';

-- 1. 业务查询：查询“计算机科学”类下价格在 50~100 之间的书（取整行，需要回表）
--    预期：type=range, key=idx_books_category_price, key_len=263, Extra=Using index condition
EXPLAIN SELECT id, title, author, price, stock FROM books
WHERE category = '计算机科学' AND price BETWEEN 50 AND 100;

-- 2. 覆盖索引：只取 (category, price) 和隐含的主键 id，不必回表
--    预期：type=range, Extra=Using where; Using index
EXPLAIN SELECT id, category, price FROM books
WHERE category = '计算机科学' AND price BETWEEN 50 AND 100;

-- 3. 分页 + 按价格排序：与索引顺序一致，没有 Using filesort
EXPLAIN SELECT id, title, author, price, stock FROM books
WHERE category = '计算机科学' AND price BETWEEN 50 AND 100
ORDER BY price, id LIMIT 20;

-- 4. 对照组：强制不使用复合索引 → type=ALL 全表扫描
EXPLAIN SELECT id, title, author, price, stock FROM books IGNORE INDEX (idx_books_category_price)
WHERE category = '计算机科学' AND price BETWEEN 50 AND 100;

-- 5. 反例：缺少前导列 category，违反最左前缀原则 → 无法用复合索引定位
EXPLAIN SELECT id, title, author, price, stock FROM books
WHERE price BETWEEN 50 AND 100;

-- 6. 实际执行耗时对比（EXPLAIN ANALYZE 会真正执行查询）
EXPLAIN ANALYZE SELECT id, title, author, price, stock FROM books
WHERE category = '计算机科学' AND price BETWEEN 50 AND 100;

EXPLAIN ANALYZE SELECT id, title, author, price, stock FROM books IGNORE INDEX (idx_books_category_price)
WHERE category = '计算机科学' AND price BETWEEN 50 AND 100;
