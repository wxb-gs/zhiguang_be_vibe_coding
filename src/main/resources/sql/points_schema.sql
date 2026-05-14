-- ============================================================
-- 积分系统建表脚本
-- ============================================================

CREATE TABLE points_account (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL UNIQUE,
    balance INT NOT NULL DEFAULT 0,
    total_recharged INT NOT NULL DEFAULT 0,
    total_spent INT NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='积分账户表';

CREATE TABLE points_transaction (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    change_type VARCHAR(32) NOT NULL COMMENT '变更类型: RECHARGE/SPEND/REFUND',
    amount INT NOT NULL COMMENT '积分变化量(正=收入,负=支出)',
    balance_after INT NOT NULL COMMENT '变更后余额',
    biz_type VARCHAR(64) NOT NULL COMMENT '业务类型: RECHARGE/AI_DESCRIBE/AI_CHAT',
    biz_id VARCHAR(64) DEFAULT '' COMMENT '关联业务ID(如recharge_order_no)',
    description VARCHAR(255) DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_user_created (user_id, created_at),
    INDEX idx_biz_type (biz_type),
    INDEX idx_biz_id (biz_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='积分流水表';

CREATE TABLE points_rule (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    rule_code VARCHAR(64) NOT NULL UNIQUE COMMENT '规则编码',
    rule_name VARCHAR(128) NOT NULL COMMENT '规则名称',
    points_cost INT NOT NULL COMMENT '单次消耗积分',
    daily_limit INT NOT NULL DEFAULT -1 COMMENT '每日限制(-1不限制)',
    is_active TINYINT NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_rule_code (rule_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='积分计费规则表';

INSERT INTO points_rule (rule_code, rule_name, points_cost, daily_limit) VALUES
('ai_describe_gen', 'AI知文描述生成', 1, 100),
('ai_chat', 'AI对话', 2, -1);

CREATE TABLE points_recharge_plan (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    plan_name VARCHAR(64) NOT NULL COMMENT '套餐名称',
    amount_yuan DECIMAL(10,2) NOT NULL COMMENT '充值金额(元)',
    base_points INT NOT NULL COMMENT '基础积分',
    bonus_points INT NOT NULL DEFAULT 0 COMMENT '赠送积分',
    sort_order INT NOT NULL DEFAULT 0,
    is_active TINYINT NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='充值套餐表';

INSERT INTO points_recharge_plan (plan_name, amount_yuan, base_points, bonus_points, sort_order) VALUES
('100积分', 10.00, 100, 0, 1),
('550积分', 50.00, 500, 50, 2),
('1200积分', 100.00, 1000, 200, 3),
('2600积分', 200.00, 2000, 600, 4),
('7000积分', 500.00, 5000, 2000, 5);

CREATE TABLE points_recharge_order (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_no VARCHAR(64) NOT NULL UNIQUE COMMENT '订单号',
    user_id BIGINT NOT NULL,
    plan_id BIGINT NOT NULL,
    amount_yuan DECIMAL(10,2) NOT NULL COMMENT '实付金额',
    total_points INT NOT NULL COMMENT '应到账积分',
    status VARCHAR(32) NOT NULL DEFAULT 'PAYING' COMMENT 'PAYING/PAID/COMPLETED/FAILED',
    msg_status VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENT(本地消息表)',
    pay_time DATETIME DEFAULT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_order_no (order_no),
    INDEX idx_user_created (user_id, created_at),
    INDEX idx_msg_status (msg_status, status, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='充值订单表(本地消息表)';
