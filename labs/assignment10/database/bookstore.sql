-- 作业10独立 MySQL 数据库（用户、图书、购物车、订单）；好友社交与购书推荐图谱存放在 Neo4j，见 database/neo4j/。
-- 首次初始化使用，不删除其他作业的数据库。
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE DATABASE IF NOT EXISTS bookstore_assignment10
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

ALTER DATABASE bookstore_assignment10
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

USE bookstore_assignment10;


CREATE TABLE users (
  id BIGINT NOT NULL AUTO_INCREMENT,
  username VARCHAR(128) NOT NULL,
  password VARCHAR(255) NOT NULL,
  role VARCHAR(32) NOT NULL DEFAULT 'CUSTOMER',
  enabled TINYINT(1) NOT NULL DEFAULT 1,
  email VARCHAR(255),
  phone VARCHAR(32),
  address VARCHAR(512),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE books (
  id BIGINT NOT NULL AUTO_INCREMENT,
  title VARCHAR(255) NOT NULL,
  author VARCHAR(255) NOT NULL,
  isbn VARCHAR(64),
  price DECIMAL(10,2) NOT NULL,
  cover VARCHAR(512),
  category VARCHAR(128),
  publisher VARCHAR(255),
  stock INT NOT NULL DEFAULT 0,
  description TEXT,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE carts (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_carts_user_id (user_id),
  CONSTRAINT fk_carts_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE cart_items (
  id BIGINT NOT NULL AUTO_INCREMENT,
  cart_id BIGINT NOT NULL,
  book_id BIGINT NOT NULL,
  quantity INT NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_cart_items_cart_book (cart_id, book_id),
  CONSTRAINT fk_cart_items_cart FOREIGN KEY (cart_id) REFERENCES carts (id) ON DELETE CASCADE,
  CONSTRAINT fk_cart_items_book FOREIGN KEY (book_id) REFERENCES books (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE orders (
  id BIGINT NOT NULL AUTO_INCREMENT,
  order_no VARCHAR(64) NOT NULL,
  user_id BIGINT NOT NULL,
  status VARCHAR(32) NOT NULL,
  total_amount DECIMAL(10,2) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_orders_order_no (order_no),
  KEY idx_orders_user_created_at (user_id, created_at),
  CONSTRAINT fk_orders_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE order_items (
  id BIGINT NOT NULL AUTO_INCREMENT,
  order_id BIGINT NOT NULL,
  book_id BIGINT NOT NULL,
  title VARCHAR(255) NOT NULL,
  author VARCHAR(255),
  cover VARCHAR(512),
  unit_price DECIMAL(10,2) NOT NULL,
  quantity INT NOT NULL,
  subtotal DECIMAL(10,2) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_order_items_order_id (order_id),
  CONSTRAINT fk_order_items_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE,
  CONSTRAINT fk_order_items_book FOREIGN KEY (book_id) REFERENCES books (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO users (id, username, password, role, enabled, email, phone, address) VALUES
(1, 'demo', '123456', 'CUSTOMER', 1, 'demo@example.com', '000-0000-0001', '示例市示例区示例路 1 号'),
(2, 'admin', 'admin123', 'ADMIN', 1, 'admin@example.com', '000-0000-0002', '示例市示例区示例路 1 号'),
-- 以下读者账号与 Neo4j 图谱初始化脚本（database/neo4j/01-init-graph.cypher）中的 User.username 一一对应。
(3, 'alice', '123456', 'CUSTOMER', 1, 'alice@example.com', NULL, NULL),
(4, 'bob', '123456', 'CUSTOMER', 1, 'bob@example.com', NULL, NULL),
(5, 'carol', '123456', 'CUSTOMER', 1, 'carol@example.com', NULL, NULL),
(6, 'dave', '123456', 'CUSTOMER', 1, 'dave@example.com', NULL, NULL),
(7, 'erin', '123456', 'CUSTOMER', 1, 'erin@example.com', NULL, NULL),
(8, 'frank', '123456', 'CUSTOMER', 1, 'frank@example.com', NULL, NULL);

INSERT INTO books (id, title, author, isbn, price, cover, category, publisher, stock, description) VALUES
(1, '深入理解计算机系统', 'Randal E. Bryant / David R. O''Hallaron', '9787111544937', 138.90, '/images/深入理解计算机系统.jpg', '计算机科学', '机械工业出版社', 1000, '系统介绍计算机系统的整体运作机制，从信息表示、程序执行到处理器体系结构与存储层次，帮助读者从程序员视角理解软硬件如何协同工作。'),
(2, '小王子', 'Antoine de Saint-Exupery', '9787020042494', 8.89, '/images/小王子.jpg', '文学小说', '人民文学出版社', 120, '以童话形式讲述成长、爱与责任，文字简洁却充满哲思，适合各年龄段读者反复阅读。'),
(3, '算法导论', 'Thomas H. Cormen 等', '9787111187776', 129.00, '/images/算法导论.jpg', '计算机科学', '机械工业出版社', 60, '经典算法教材，涵盖排序、图算法、动态规划等核心内容，兼顾理论与实践。'),
(4, '三体', '刘慈欣', '9787536692930', 49.00, '/images/三体.jpg', '科幻小说', '重庆出版社', 88, '中国科幻代表作，讲述人类文明与外星文明的接触与冲突，设定宏大，思想深刻。'),
(5, '人类简史', 'Yuval Noah Harari', '9787508647357', 45.00, '/images/人类简史.jpg', '历史社科', '中信出版社', 30, '从认知革命、农业革命到科学革命，梳理人类社会演化路径，帮助读者从宏观视角理解文明发展。'),
(6, '架构整洁之道', 'Robert C. Martin', '9787121347962', 79.00, NULL, '计算机科学', '电子工业出版社', 50, '讨论软件架构的基本原则：组件划分、依赖方向与边界，帮助开发者构建易于维护和演进的系统。');

-- 初始历史订单（状态 paid），与 database/neo4j/01-init-graph.cypher 中的 13 条 (:User)-[:PURCHASED]->(:Book) 边一一对应，
-- 保证推荐页“已购图书（WHERE NOT 过滤）”、我的订单、管理员订单及购书统计口径完全一致。
INSERT INTO orders (id, order_no, user_id, status, total_amount, created_at) VALUES
(1, 'ORD20261201090001', 1, 'paid', 138.90, '2026-12-01 09:00:00'),
(2, 'ORD20261202101502', 3, 'paid', 325.79, '2026-12-02 10:15:00'),
(3, 'ORD20261203142003', 4, 'paid', 223.00, '2026-12-03 14:20:00'),
(4, 'ORD20261204163004', 5, 'paid', 49.00,  '2026-12-04 16:30:00'),
(5, 'ORD20261205111005', 6, 'paid', 178.00, '2026-12-05 11:10:00'),
(6, 'ORD20261206154506', 7, 'paid', 45.00,  '2026-12-06 15:45:00'),
(7, 'ORD20261207190007', 8, 'paid', 79.00,  '2026-12-07 19:00:00');

INSERT INTO order_items (id, order_id, book_id, title, author, cover, unit_price, quantity, subtotal) VALUES
(1,  1, 1, '深入理解计算机系统', 'Randal E. Bryant / David R. O''Hallaron', '/images/深入理解计算机系统.jpg', 138.90, 1, 138.90),
(2,  2, 1, '深入理解计算机系统', 'Randal E. Bryant / David R. O''Hallaron', '/images/深入理解计算机系统.jpg', 138.90, 1, 138.90),
(3,  2, 2, '小王子', 'Antoine de Saint-Exupery', '/images/小王子.jpg', 8.89, 1, 8.89),
(4,  2, 3, '算法导论', 'Thomas H. Cormen 等', '/images/算法导论.jpg', 129.00, 1, 129.00),
(5,  2, 4, '三体', '刘慈欣', '/images/三体.jpg', 49.00, 1, 49.00),
(6,  3, 3, '算法导论', 'Thomas H. Cormen 等', '/images/算法导论.jpg', 129.00, 1, 129.00),
(7,  3, 4, '三体', '刘慈欣', '/images/三体.jpg', 49.00, 1, 49.00),
(8,  3, 5, '人类简史', 'Yuval Noah Harari', '/images/人类简史.jpg', 45.00, 1, 45.00),
(9,  4, 4, '三体', '刘慈欣', '/images/三体.jpg', 49.00, 1, 49.00),
(10, 5, 3, '算法导论', 'Thomas H. Cormen 等', '/images/算法导论.jpg', 129.00, 1, 129.00),
(11, 5, 4, '三体', '刘慈欣', '/images/三体.jpg', 49.00, 1, 49.00),
(12, 6, 5, '人类简史', 'Yuval Noah Harari', '/images/人类简史.jpg', 45.00, 1, 45.00),
(13, 7, 6, '架构整洁之道', 'Robert C. Martin', NULL, 79.00, 1, 79.00);

SET FOREIGN_KEY_CHECKS = 1;
