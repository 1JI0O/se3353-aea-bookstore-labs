SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE DATABASE IF NOT EXISTS bookstore
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

ALTER DATABASE bookstore
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

USE bookstore;

DROP TABLE IF EXISTS order_items;
DROP TABLE IF EXISTS orders;
DROP TABLE IF EXISTS cart_items;
DROP TABLE IF EXISTS carts;
DROP TABLE IF EXISTS books;
DROP TABLE IF EXISTS users;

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
(2, 'admin', 'admin123', 'ADMIN', 1, 'admin@example.com', '000-0000-0002', '示例市示例区示例路 1 号');

INSERT INTO books (id, title, author, isbn, price, cover, category, publisher, stock, description) VALUES
(1, '深入理解计算机系统', 'Randal E. Bryant / David R. O''Hallaron', '9787111544937', 138.90, '/images/深入理解计算机系统.jpg', '计算机科学', '机械工业出版社', 1000, '系统介绍计算机系统的整体运作机制，从信息表示、程序执行到处理器体系结构与存储层次，帮助读者从程序员视角理解软硬件如何协同工作。'),
(2, '小王子', 'Antoine de Saint-Exupery', '9787020042494', 8.89, '/images/小王子.jpg', '文学小说', '人民文学出版社', 120, '以童话形式讲述成长、爱与责任，文字简洁却充满哲思，适合各年龄段读者反复阅读。'),
(3, '算法导论', 'Thomas H. Cormen 等', '9787111187776', 129.00, '/images/算法导论.jpg', '计算机科学', '机械工业出版社', 60, '经典算法教材，涵盖排序、图算法、动态规划等核心内容，兼顾理论与实践。'),
(4, '三体', '刘慈欣', '9787536692930', 49.00, '/images/三体.jpg', '科幻小说', '重庆出版社', 88, '中国科幻代表作，讲述人类文明与外星文明的接触与冲突，设定宏大，思想深刻。'),
(5, '人类简史', 'Yuval Noah Harari', '9787508647357', 45.00, '/images/人类简史.jpg', '历史社科', '中信出版社', 30, '从认知革命、农业革命到科学革命，梳理人类社会演化路径，帮助读者从宏观视角理解文明发展。');

SET FOREIGN_KEY_CHECKS = 1;
