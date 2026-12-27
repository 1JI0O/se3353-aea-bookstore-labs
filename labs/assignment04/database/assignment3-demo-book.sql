-- Optional, additive demo fixture. Safe to run repeatedly; never drops or updates existing records.
USE bookstore_assignment4;

INSERT INTO books (title, author, isbn, price, cover, category, publisher, stock, description)
SELECT '微服务设计（作业演示书目）', '演示资料', '9780000000019', 69.00, NULL,
       '计算机科学', '演示书店', 16,
       '介绍微服务架构、服务拆分、服务间通信与分布式系统实践；本书目专为课程演示创建，并非真实出版物。'
WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '9780000000019');
