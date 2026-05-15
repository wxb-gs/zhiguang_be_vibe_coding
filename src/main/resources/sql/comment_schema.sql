-- ============================================================
-- 评论系统建表脚本
-- ============================================================

CREATE TABLE comment (
    id BIGINT PRIMARY KEY,
    knowpost_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    content TEXT NOT NULL COMMENT '富文本内容 JSON',
    like_count INT NOT NULL DEFAULT 0 COMMENT '点赞数（异步刷新兜底）',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING_REVIEW' COMMENT 'APPROVED/PENDING_REVIEW/HIDDEN_PENDING/REJECTED/DELETED',
    is_pinned TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_knowpost_status (knowpost_id, status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评论表';

CREATE TABLE comment_like (
    id BIGINT PRIMARY KEY,
    comment_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_comment_user (comment_id, user_id),
    INDEX idx_comment_id (comment_id),
    INDEX idx_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评论点赞表';

CREATE TABLE comment_report (
    id BIGINT PRIMARY KEY,
    comment_id BIGINT NOT NULL,
    reporter_id BIGINT NOT NULL,
    reason VARCHAR(255) NOT NULL DEFAULT '' COMMENT '举报原因',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/HANDLED',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_comment_id (comment_id),
    INDEX idx_reporter (reporter_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评论举报表';

-- user 表新增 comment_tier 字段
ALTER TABLE users ADD COLUMN comment_tier VARCHAR(16) NOT NULL DEFAULT 'NORMAL' COMMENT 'TRUSTED/NORMAL/RESTRICTED';
