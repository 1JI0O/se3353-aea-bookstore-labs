-- 作业11独立 MySQL 数据库（用户、图书、购物车、订单）；图书语义向量存放在 Milvus Collection `book_vectors`。
-- 首次初始化使用，不删除其他作业的数据库。
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE DATABASE IF NOT EXISTS bookstore_assignment11
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

ALTER DATABASE bookstore_assignment11
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

USE bookstore_assignment11;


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

-- 16 本涵盖 5 大分类的测试图书（满足 >=10 本、多分类、多价格带要求），
-- 用于通过 Embedding 模型向量化并批量 Upsert 至 Milvus `book_vectors` Collection。
INSERT INTO books (id, title, author, isbn, price, cover, category, publisher, stock, description) VALUES
(1, '深入理解计算机系统', 'Randal E. Bryant / David R. O''Hallaron', '9787111544937', 138.90, '/images/深入理解计算机系统.jpg', '计算机科学', '机械工业出版社', 1000, '系统介绍计算机系统的整体运作机制，从信息表示、程序执行到处理器体系结构与存储层次，帮助读者从程序员视角理解软硬件如何协同工作。'),
(2, '小王子', 'Antoine de Saint-Exupery', '9787020042494', 8.89, '/images/小王子.jpg', '文学小说', '人民文学出版社', 120, '以童话形式讲述成长、爱与责任，文字简洁却充满哲思，适合各年龄段读者反复阅读。'),
(3, '算法导论', 'Thomas H. Cormen 等', '9787111187776', 129.00, '/images/算法导论.jpg', '计算机科学', '机械工业出版社', 60, '经典算法教材，涵盖排序、图算法、动态规划等核心内容，兼顾理论与实践。'),
(4, '三体', '刘慈欣', '9787536692930', 49.00, '/images/三体.jpg', '科幻小说', '重庆出版社', 88, '中国科幻代表作，讲述人类文明与外星文明的接触与冲突，设定宏大，思想深刻。'),
(5, '人类简史', 'Yuval Noah Harari', '9787508647357', 45.00, '/images/人类简史.jpg', '历史社科', '中信出版社', 30, '从认知革命、农业革命到科学革命，梳理人类社会演化路径，帮助读者从宏观视角理解文明发展。'),
(6, '架构整洁之道', 'Robert C. Martin', '9787121347962', 79.00, '/images/cover-6.svg', '计算机科学', '电子工业出版社', 50, '讨论软件架构的基本原则：组件划分、依赖方向与边界，帮助开发者构建易于维护和演进的系统。'),
(7, '数据密集型应用系统设计', 'Martin Kleppmann', '9787519822576', 128.00, '/images/cover-7.svg', '计算机科学', '中国电力出版社', 45, '深入探讨现代数据软件的架构基石，系统解析存储引擎、数据编码、多副本复制、分片分区、事务一致性与流式批处理等核心机制，帮助工程师构建高可靠、可扩展的数据基础设施。'),
(8, '代码整洁之道', 'Robert C. Martin', '9787115216878', 59.00, '/images/cover-8.svg', '计算机科学', '人民邮电出版社', 75, '围绕命名规范、函数拆分、异常处理、单元测试与持续重构给出工程实践准则，帮助程序员写出清晰可读、易于协作的高质量代码。'),
(9, '银河帝国：基地', 'Isaac Asimov', '9787539952710', 58.00, '/images/cover-9.svg', '科幻小说', '江苏文艺出版社', 64, '以心理史学预言庞大星际王朝的衰落，描绘银河边缘的学者与政治家在数百年黑暗纪元中守护知识火种、重建星海秩序的壮阔传奇。'),
(10, '沙丘', 'Frank Herbert', '9787539997490', 68.00, '/images/cover-10.svg', '科幻小说', '江苏凤凰文艺出版社', 52, '在寸草不生的荒漠星球厄拉科斯上，围绕珍贵香料资源展开家族权谋、生态改造、信仰觉醒与命运抗争的宏大史诗。'),
(11, '百年孤独', '加西亚·马尔克斯', '9787544253994', 55.00, '/images/cover-11.svg', '文学小说', '南海出版公司', 90, '围绕布恩迪亚一家七代人在马孔多小镇的传奇浮沉展开，以瑰丽奇幻的叙事交织时间循环、爱欲执念与宿命孤独。'),
(12, '活着', '余华', '9787506365437', 39.00, '/images/cover-12.svg', '文学小说', '作家出版社', 110, '通过普通农人福贵历经时代剧变与亲人离别的一生，克制而深沉地展现个体在苦难中的坚韧生命力。'),
(13, '枪炮、病菌与钢铁', 'Jared Diamond', '9787532770007', 65.00, '/images/cover-13.svg', '历史社科', '上海译文出版社', 40, '结合地理环境、农业起源、驯化动植物与传染病演化，剖析不同大洲社会发展速度差异背后的自然与制度动因。'),
(14, '万历十五年', '黄仁宇', '9787108009821', 42.00, '/images/cover-14.svg', '历史社科', '生活·读书·新知三联书店', 58, '聚焦明朝看似平静的一年，透过皇帝、首辅、名将与清官的命运切片，以大历史视角解析传统官僚体制的结构困境。'),
(15, '思考，快与慢', 'Daniel Kahneman', '9787508633558', 69.00, '/images/cover-15.svg', '商业心理', '中信出版社', 70, '诺贝尔经济学奖得主剖析大脑双系统运作机制：快速自动的感性反应与缓慢审慎的分析思维如何塑造日常判断、风险评估与行为误差。'),
(16, '原则', 'Ray Dalio', '9787508684031', 88.00, '/images/cover-16.svg', '商业心理', '中信出版社', 48, '桥水基金创始人总结数十年投资与组织管理经验，提炼极度求真、极度透明与系统化复盘的生活和工作方法论。');

SET FOREIGN_KEY_CHECKS = 1;
