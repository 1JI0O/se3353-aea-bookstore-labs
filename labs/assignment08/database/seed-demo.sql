-- 演示账号与 6 本真实图书（沿用作业7数据），在 schema.sql 之后执行。
SET NAMES utf8mb4;

USE bookstore_assignment8_inventory;
INSERT INTO books (id, title, author, isbn, price, cover, category, publisher, stock, description) VALUES
(1, '深入理解计算机系统', 'Randal E. Bryant / David R. O''Hallaron', '9787111544937', 138.90, '/images/深入理解计算机系统.jpg', '计算机科学', '机械工业出版社', 1000, '系统介绍计算机系统的整体运作机制，从信息表示、程序执行到处理器体系结构与存储层次，帮助读者从程序员视角理解软硬件如何协同工作。'),
(2, '小王子', 'Antoine de Saint-Exupery', '9787020042494', 8.89, '/images/小王子.jpg', '文学小说', '人民文学出版社', 120, '以童话形式讲述成长、爱与责任，文字简洁却充满哲思，适合各年龄段读者反复阅读。'),
(3, '算法导论', 'Thomas H. Cormen 等', '9787111187776', 129.00, '/images/算法导论.jpg', '计算机科学', '机械工业出版社', 60, '经典算法教材，涵盖排序、图算法、动态规划等核心内容，兼顾理论与实践。'),
(4, '三体', '刘慈欣', '9787536692930', 49.00, '/images/三体.jpg', '科幻小说', '重庆出版社', 88, '中国科幻代表作，讲述人类文明与外星文明的接触与冲突，设定宏大，思想深刻。'),
(5, '人类简史', 'Yuval Noah Harari', '9787508647357', 45.00, '/images/人类简史.jpg', '历史社科', '中信出版社', 30, '从认知革命、农业革命到科学革命，梳理人类社会演化路径，帮助读者从宏观视角理解文明发展。'),
(6, '架构整洁之道（限量促销）', 'Robert C. Martin', '9787121347962', 29.90, NULL, '计算机科学', '电子工业出版社', 3, '促销活动限量 3 本，用于演示订单排队：库存扣完后，后续排队订单会在异步处理时失败并通过 SSE 推送原因。');

USE bookstore_assignment8_order;
INSERT INTO users (id, username, nickname, password, role, enabled, email, phone, address) VALUES
(1, 'demo', '书虫小明', '123456', 'CUSTOMER', 1, 'demo@example.com', '000-0000-0001', '示例市示例区示例路 1 号'),
(2, 'admin', '店长', 'admin123', 'ADMIN', 1, 'admin@example.com', '000-0000-0002', '示例市示例区示例路 1 号');
