-- MySQL 8.0.13 이상. 새 DB와 기존 DB 모두 이 파일 전체를 실행한다.
-- 기존 상품에 단가가 없으면 해당 행을 확인해 실제 단가를 입력한 뒤 다시 실행한다.
SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS soboksobok
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

USE soboksobok;

-- 회원 테이블
CREATE TABLE IF NOT EXISTS users (
    user_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    login_id VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    age INT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- 월별 목표 지출액 테이블
CREATE TABLE IF NOT EXISTS monthly_goals (
    goal_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    goal_month DATE NOT NULL,
    target_amount BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_goals_user
        FOREIGN KEY (user_id)
        REFERENCES users(user_id),

    CONSTRAINT uq_user_goal_month
        UNIQUE (user_id, goal_month),

    CONSTRAINT chk_target_amount
        CHECK (target_amount > 0)
) ENGINE=InnoDB;

-- 카테고리 테이블
CREATE TABLE IF NOT EXISTS categories (
    category_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NULL,
    parent_id BIGINT NULL,
    name VARCHAR(80) NOT NULL,
    icon_key VARCHAR(32) NULL COMMENT '개인 상위 카테고리 아이콘',
    default_spending_type ENUM('FIXED', 'VARIABLE') NULL,
    CONSTRAINT fk_categories_user FOREIGN KEY (user_id) REFERENCES users(user_id),
    CONSTRAINT fk_categories_parent FOREIGN KEY (parent_id) REFERENCES categories(category_id),
    -- 공통 상위는 이름별로, 공통 하위는 같은 부모 안에서만 이름 중복을 막는다.
    UNIQUE KEY uq_categories_public_parent_name
        ((CASE WHEN user_id IS NULL AND parent_id IS NULL THEN name END)),
    UNIQUE KEY uq_categories_public_child_name
        (parent_id, (CASE WHEN user_id IS NULL THEN name END))
) ENGINE=InnoDB;

-- 기존 AI 분류 쿼리가 참조하는 사용자별 설정 테이블
CREATE TABLE IF NOT EXISTS category_preferences (
    user_id BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    default_spending_type ENUM('FIXED', 'VARIABLE') NOT NULL,
    PRIMARY KEY (user_id, category_id),
    FOREIGN KEY (user_id) REFERENCES users(user_id),
    FOREIGN KEY (category_id) REFERENCES categories(category_id)
) ENGINE=InnoDB;

-- C006: 거래 단위 지출은 expenses에, 상품별로 분류한 영수증은 expense_items에 태그를 저장한다.
CREATE TABLE IF NOT EXISTS expenses (
    expense_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    category_id BIGINT NULL,
    original_expense_id BIGINT NULL,
    merchant_name VARCHAR(150) NOT NULL,
    spent_at DATETIME NOT NULL,
    total_amount BIGINT NOT NULL,
    transaction_type ENUM('PAYMENT', 'REFUND', 'CANCEL') NOT NULL DEFAULT 'PAYMENT',
    spending_type ENUM('FIXED', 'VARIABLE') NULL,
    source_type ENUM('RECEIPT', 'CARD', 'SMS', 'MANUAL') NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_expenses_user_date (user_id, spent_at),
    FOREIGN KEY (user_id) REFERENCES users(user_id),
    FOREIGN KEY (category_id) REFERENCES categories(category_id),
    FOREIGN KEY (original_expense_id) REFERENCES expenses(expense_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS expense_items (
    item_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    original_item_id BIGINT NULL,
    expense_id BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    item_name VARCHAR(200) NOT NULL,
    quantity DECIMAL(12,3) NOT NULL,
    unit_price BIGINT NOT NULL,
    item_amount BIGINT NOT NULL,
    spending_type ENUM('FIXED', 'VARIABLE') NOT NULL,
    FOREIGN KEY (original_item_id) REFERENCES expense_items(item_id),
    FOREIGN KEY (expense_id) REFERENCES expenses(expense_id),
    FOREIGN KEY (category_id) REFERENCES categories(category_id)
) ENGINE=InnoDB;

-- 등록별 요청 키를 계정 안에서만 구분한다. 삭제한 결제의 재전송도 새 결제로 만들지 않는다.
CREATE TABLE IF NOT EXISTS expense_save_requests (
    user_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expense_id BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, request_key),
    FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE,
    FOREIGN KEY (expense_id) REFERENCES expenses(expense_id) ON DELETE SET NULL
) ENGINE=InnoDB;

-- 아이콘 기능 추가 전에 생성한 카테고리 테이블도 최신 조회 쿼리와 맞춘다.
SET @category_icon_ddl = IF(EXISTS(
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'categories' AND column_name = 'icon_key'
), 'DO 0', 'ALTER TABLE categories ADD COLUMN icon_key VARCHAR(32) NULL');
PREPARE category_icon_stmt FROM @category_icon_ddl;
EXECUTE category_icon_stmt;
DEALLOCATE PREPARE category_icon_stmt;

-- 부분 환불은 이름이 같은 상품도 원래 상품 번호로 구분한다.
SET @original_item_ddl = IF(EXISTS(
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'expense_items' AND column_name = 'original_item_id'
), 'DO 0', 'ALTER TABLE expense_items ADD COLUMN original_item_id BIGINT NULL,
    ADD FOREIGN KEY (original_item_id) REFERENCES expense_items(item_id)');
PREPARE original_item_stmt FROM @original_item_ddl;
EXECUTE original_item_stmt;
DEALLOCATE PREPARE original_item_stmt;

-- CREATE TABLE IF NOT EXISTS는 기존 테이블의 컬럼을 바꾸지 않는다.
-- 이전 버전의 상품명 길이와 단가 제약만 필요한 경우에 변경한다.
SET @item_name_ddl = IF(EXISTS(
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'expense_items'
      AND column_name = 'item_name' AND character_maximum_length < 200
), 'ALTER TABLE expense_items MODIFY COLUMN item_name VARCHAR(200) NOT NULL', 'DO 0');
PREPARE item_name_stmt FROM @item_name_ddl;
EXECUTE item_name_stmt;
DEALLOCATE PREPARE item_name_stmt;

-- 누락된 단가를 0원으로 덮어쓰지 않는다. 보완이 필요한 경우에만 대상 행을 표시한다.
SET @unit_price_ddl = CASE
    WHEN NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'expense_items'
          AND column_name = 'unit_price' AND is_nullable = 'YES'
    ) THEN 'DO 0'
    WHEN EXISTS (SELECT 1 FROM expense_items WHERE unit_price IS NULL)
        THEN 'SELECT item_id, expense_id, item_name,
                     ''단가 필수 적용 보류. 실제 단가를 입력하고 schema.sql을 다시 실행하세요.'' AS migration_warning
              FROM expense_items WHERE unit_price IS NULL'
    ELSE 'ALTER TABLE expense_items MODIFY COLUMN unit_price BIGINT NOT NULL'
END;
PREPARE unit_price_stmt FROM @unit_price_ddl;
EXECUTE unit_price_stmt;
DEALLOCATE PREPARE unit_price_stmt;

START TRANSACTION;

-- 기본 상위 8개. UNIQUE 키가 중복되면 기존 행을 그대로 둔다.
INSERT INTO categories (name)
VALUES
    ('식비'),
    ('쇼핑'),
    ('교통'),
    ('주거·공과금'),
    ('통신·구독'),
    ('여가'),
    ('건강'),
    ('기타'),
    ('할인')
ON DUPLICATE KEY UPDATE category_id = category_id;

-- 상위 ID는 DB마다 다를 수 있어 이름으로 찾아 둔다.
SET @food_id = (SELECT category_id FROM categories WHERE user_id IS NULL AND parent_id IS NULL AND name = '식비');
SET @shopping_id = (SELECT category_id FROM categories WHERE user_id IS NULL AND parent_id IS NULL AND name = '쇼핑');
SET @transport_id = (SELECT category_id FROM categories WHERE user_id IS NULL AND parent_id IS NULL AND name = '교통');
SET @housing_id = (SELECT category_id FROM categories WHERE user_id IS NULL AND parent_id IS NULL AND name = '주거·공과금');
SET @subscription_id = (SELECT category_id FROM categories WHERE user_id IS NULL AND parent_id IS NULL AND name = '통신·구독');
SET @leisure_id = (SELECT category_id FROM categories WHERE user_id IS NULL AND parent_id IS NULL AND name = '여가');
SET @health_id = (SELECT category_id FROM categories WHERE user_id IS NULL AND parent_id IS NULL AND name = '건강');
SET @discount_id = (SELECT category_id FROM categories WHERE user_id IS NULL AND parent_id IS NULL AND name = '할인');
SET @other_id = (SELECT category_id FROM categories WHERE user_id IS NULL AND parent_id IS NULL AND name = '기타');

-- 기본 하위 29개. 같은 부모 아래 같은 이름이 있으면 기존 태그도 유지한다.
INSERT INTO categories (parent_id, name, default_spending_type)
VALUES
    -- 식비
    (@food_id, '외식', 'VARIABLE'),
    (@food_id, '배달', 'VARIABLE'),
    (@food_id, '장보기', 'VARIABLE'),
    (@food_id, '카페·음료', 'VARIABLE'),

    -- 쇼핑
    (@shopping_id, '의류', 'VARIABLE'),
    (@shopping_id, '뷰티', 'VARIABLE'),
    (@shopping_id, '생활용품', 'VARIABLE'),
    (@shopping_id, '기타 쇼핑', 'VARIABLE'),

    -- 교통
    (@transport_id, '대중교통', 'VARIABLE'),
    (@transport_id, '택시', 'VARIABLE'),
    (@transport_id, '주유', 'VARIABLE'),
    (@transport_id, '정기 교통권', 'FIXED'),

    -- 주거·공과금
    (@housing_id, '월세', 'FIXED'),
    (@housing_id, '전기', 'FIXED'),
    (@housing_id, '가스', 'FIXED'),
    (@housing_id, '수도', 'FIXED'),
    (@housing_id, '관리비', 'FIXED'),

    -- 통신·구독
    (@subscription_id, '통신비', 'FIXED'),
    (@subscription_id, 'OTT 구독', 'FIXED'),
    (@subscription_id, '음악 구독', 'FIXED'),
    (@subscription_id, '소프트웨어 구독', 'FIXED'),

    -- 여가
    (@leisure_id, '문화생활', 'VARIABLE'),
    (@leisure_id, '여행', 'VARIABLE'),
    (@leisure_id, '취미', 'VARIABLE'),

    -- 건강
    (@health_id, '병원', 'VARIABLE'),
    (@health_id, '약국', 'VARIABLE'),
    (@health_id, '운동용품', 'VARIABLE'),
    (@health_id, '정기 헬스장 이용료', 'FIXED'),

    -- 기타
    (@other_id, '분류되지 않은 지출', 'VARIABLE'),
    (@discount_id, '할인', 'VARIABLE')
ON DUPLICATE KEY UPDATE category_id = category_id;

COMMIT;

-- Agent report persistence (existing DBs may run savings-report.sql on its own).
CREATE TABLE IF NOT EXISTS savings_report_jobs (
    sequence_id BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    user_id BIGINT NOT NULL,
    report_month CHAR(7) NOT NULL,
    input_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) NOT NULL,
    snapshot_json LONGTEXT NOT NULL,
    result_json LONGTEXT NULL,
    quiz_json LONGTEXT NOT NULL,
    error_code VARCHAR(64) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_report_snapshot (user_id, report_month, input_hash),
    FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS consumption_reflections (
    user_id BIGINT NOT NULL,
    expense_id BIGINT NOT NULL,
    source_month CHAR(7) NOT NULL,
    effective_month CHAR(7) NOT NULL,
    choice ENUM('SATISFIED','REGRETTED','ESSENTIAL') NOT NULL,
    answered_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, expense_id),
    INDEX idx_reflection_effective (user_id, effective_month),
    FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE,
    FOREIGN KEY (expense_id) REFERENCES expenses(expense_id) ON DELETE CASCADE
) ENGINE=InnoDB;
