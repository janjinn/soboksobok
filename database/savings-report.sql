-- Run against the existing application database. No existing data is changed.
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

-- Upgrade an early report table without touching existing reports or expenses.
SET @report_sequence_ddl = IF(EXISTS(
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'savings_report_jobs' AND column_name = 'sequence_id'
), 'DO 0', 'ALTER TABLE savings_report_jobs ADD COLUMN sequence_id BIGINT NOT NULL AUTO_INCREMENT UNIQUE');
PREPARE report_sequence_stmt FROM @report_sequence_ddl;
EXECUTE report_sequence_stmt;
DEALLOCATE PREPARE report_sequence_stmt;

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
