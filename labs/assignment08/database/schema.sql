-- =====================================================================================
-- 作业8 书店系统建表 DDL（MySQL 8.0.16+，InnoDB，utf8mb4）
--
-- 沿用作业7的微服务拆分：
--   bookstore_assignment8_inventory  库存服务独占：books（图书表）
--   bookstore_assignment8_order      订单服务独占：users（用户表）、orders（订单主表）、
--                                    order_items（订单详情表）以及购物车、排队票据
-- 两个库由不同服务、不同数据源访问，跨库无法 JOIN，也不建跨库外键。
--
-- 反范式化冗余字段（详见 ../评分标准完成情况.md 第 B 节）：
--   orders.user_nickname        下单时的用户昵称快照          ← users.nickname
--   orders.item_count           订单行数                      ← COUNT(order_items)
--   orders.total_quantity       图书总册数                    ← SUM(order_items.quantity)
--   orders.book_snapshot        全部图书的 JSON 快照          ← order_items + books
--   order_items.title/author/isbn/cover/unit_price  单行图书快照 ← books
--
-- 复合索引 books.idx_books_category_price (category, price) 用于“某分类下按价格区间查书 / 按价格排序”。
-- 仅用于全新初始化：scripts/init-db.py 会在库中已有表时拒绝执行。
-- =====================================================================================
SET NAMES utf8mb4;

-- -------------------------------------------------------------------------------------
-- 库存库：图书表
-- -------------------------------------------------------------------------------------
CREATE DATABASE IF NOT EXISTS bookstore_assignment8_inventory
  DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci;
USE bookstore_assignment8_inventory;

CREATE TABLE books (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT      COMMENT '图书 ID，代理主键',
  title       VARCHAR(255)    NOT NULL                     COMMENT '书名',
  author      VARCHAR(255)    NOT NULL                     COMMENT '作者',
  isbn        VARCHAR(17)     NULL                         COMMENT 'ISBN-13，可含连字符；未知时为 NULL',
  price       DECIMAL(10,2)   NOT NULL                     COMMENT '售价（元），定点数避免浮点误差',
  cover       VARCHAR(512)    NULL                         COMMENT '封面 URL',
  category    VARCHAR(64)     NOT NULL DEFAULT '未分类'     COMMENT '分类，复合索引前导列',
  publisher   VARCHAR(128)    NULL                         COMMENT '出版社',
  stock       INT             NOT NULL DEFAULT 0           COMMENT '库存册数',
  description TEXT            NULL                         COMMENT '简介，大字段不进入任何索引',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_books_isbn (isbn),
  -- 等值列 category 在前、范围/排序列 price 在后：category = ? 定位到一段连续索引，
  -- 段内 price 有序，BETWEEN 只扫描命中的区间，ORDER BY price 无需 filesort。
  KEY idx_books_category_price (category, price),
  CONSTRAINT ck_books_price CHECK (price >= 0),
  CONSTRAINT ck_books_stock CHECK (stock >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='图书表';

-- Seata AT 模式回滚日志（库存分支）
CREATE TABLE undo_log (
  branch_id     BIGINT       NOT NULL,
  xid           VARCHAR(128) NOT NULL,
  context       VARCHAR(128) NOT NULL,
  rollback_info LONGBLOB     NOT NULL,
  log_status    INT          NOT NULL,
  log_created   DATETIME(6)  NOT NULL,
  log_modified  DATETIME(6)  NOT NULL,
  UNIQUE KEY ux_undo_log (xid, branch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- -------------------------------------------------------------------------------------
-- 订单库：用户表、订单主表、订单详情表及配套表
-- -------------------------------------------------------------------------------------
CREATE DATABASE IF NOT EXISTS bookstore_assignment8_order
  DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci;
USE bookstore_assignment8_order;

CREATE TABLE users (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT  COMMENT '用户 ID，代理主键',
  username   VARCHAR(64)     NOT NULL                 COMMENT '登录名，唯一且不可修改',
  nickname   VARCHAR(64)     NOT NULL                 COMMENT '昵称，可修改；下单时复制到 orders.user_nickname',
  password   VARCHAR(255)    NOT NULL                 COMMENT '密码（课程演示沿用前几次作业的明文存储）',
  role       VARCHAR(16)     NOT NULL DEFAULT 'CUSTOMER' COMMENT '角色：CUSTOMER / ADMIN',
  enabled    TINYINT(1)      NOT NULL DEFAULT 1       COMMENT '1 启用 / 0 禁用',
  email      VARCHAR(255)    NULL,
  phone      VARCHAR(32)     NULL,
  address    VARCHAR(512)    NULL,
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_users_username (username),
  CONSTRAINT ck_users_role CHECK (role IN ('CUSTOMER', 'ADMIN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';

CREATE TABLE orders (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '订单 ID，代理主键',
  order_no       VARCHAR(32)     NOT NULL                COMMENT '业务订单号，对外展示',
  user_id        BIGINT UNSIGNED NOT NULL                COMMENT '下单用户',
  user_nickname  VARCHAR(64)     NOT NULL                COMMENT '【冗余】下单时的用户昵称快照，列表展示免 JOIN users',
  status         VARCHAR(16)     NOT NULL DEFAULT 'pending' COMMENT '订单状态',
  total_amount   DECIMAL(12,2)   NOT NULL                COMMENT '订单总额（元）',
  item_count     INT             NOT NULL                COMMENT '【冗余】订单行数',
  total_quantity INT             NOT NULL                COMMENT '【冗余】图书总册数',
  book_snapshot  JSON            NOT NULL                COMMENT '【冗余】图书快照：[{bookId,title,author,isbn,cover,unitPrice,quantity,subtotal}]',
  created_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '下单时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_orders_order_no (order_no),
  -- “我的订单”按用户 + 时间倒序分页，复合索引同时覆盖过滤和排序
  KEY idx_orders_user_created_at (user_id, created_at),
  KEY idx_orders_created_at (created_at),
  CONSTRAINT fk_orders_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT ck_orders_status CHECK (status IN ('pending', 'paid', 'shipped', 'cancelled')),
  CONSTRAINT ck_orders_amount CHECK (total_amount >= 0),
  CONSTRAINT ck_orders_counts CHECK (item_count > 0 AND total_quantity >= item_count)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订单主表';

CREATE TABLE order_items (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '订单行 ID',
  order_id   BIGINT UNSIGNED NOT NULL                COMMENT '所属订单',
  book_id    BIGINT UNSIGNED NOT NULL                COMMENT '图书 ID（逻辑引用库存库 books.id，跨库不建外键）',
  title      VARCHAR(255)    NOT NULL                COMMENT '【冗余】下单时书名',
  author     VARCHAR(255)    NULL                    COMMENT '【冗余】下单时作者',
  isbn       VARCHAR(17)     NULL                    COMMENT '【冗余】下单时 ISBN',
  cover      VARCHAR(512)    NULL                    COMMENT '【冗余】下单时封面',
  unit_price DECIMAL(10,2)   NOT NULL                COMMENT '【冗余】成交单价，不随 books.price 变化',
  quantity   INT             NOT NULL                COMMENT '购买册数',
  subtotal   DECIMAL(12,2)   NOT NULL                COMMENT '小计 = unit_price × quantity',
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_items_order_book (order_id, book_id),
  KEY idx_order_items_book_id (book_id),
  CONSTRAINT fk_order_items_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE,
  CONSTRAINT ck_order_items_quantity CHECK (quantity > 0),
  CONSTRAINT ck_order_items_price CHECK (unit_price >= 0 AND subtotal >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订单详情表';

CREATE TABLE carts (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id    BIGINT UNSIGNED NOT NULL,
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_carts_user_id (user_id),
  CONSTRAINT fk_carts_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='购物车';

CREATE TABLE cart_items (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  cart_id    BIGINT UNSIGNED NOT NULL,
  book_id    BIGINT UNSIGNED NOT NULL,
  quantity   INT             NOT NULL,
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_cart_items_cart_book (cart_id, book_id),
  KEY idx_cart_items_book_id (book_id),
  CONSTRAINT fk_cart_items_cart FOREIGN KEY (cart_id) REFERENCES carts (id) ON DELETE CASCADE,
  CONSTRAINT ck_cart_items_quantity CHECK (quantity > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='购物车条目';

CREATE TABLE order_tickets (
  id         CHAR(36)        NOT NULL COMMENT 'Kafka 排队票据 UUID',
  user_id    BIGINT UNSIGNED NOT NULL,
  status     VARCHAR(16)     NOT NULL,
  message    VARCHAR(255)    NULL,
  order_id   BIGINT UNSIGNED NULL,
  created_at DATETIME(3)     NOT NULL,
  updated_at DATETIME(3)     NOT NULL,
  PRIMARY KEY (id),
  KEY idx_order_tickets_user_created_at (user_id, created_at),
  CONSTRAINT fk_order_tickets_user FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT fk_order_tickets_order FOREIGN KEY (order_id) REFERENCES orders (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='异步下单排队票据';

-- Seata AT 模式回滚日志（订单分支）
CREATE TABLE undo_log (
  branch_id     BIGINT       NOT NULL,
  xid           VARCHAR(128) NOT NULL,
  context       VARCHAR(128) NOT NULL,
  rollback_info LONGBLOB     NOT NULL,
  log_status    INT          NOT NULL,
  log_created   DATETIME(6)  NOT NULL,
  log_modified  DATETIME(6)  NOT NULL,
  UNIQUE KEY ux_undo_log (xid, branch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
