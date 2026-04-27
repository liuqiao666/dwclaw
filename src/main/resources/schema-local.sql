CREATE TABLE IF NOT EXISTS dn_datasource (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    type VARCHAR(20) NOT NULL,
    host VARCHAR(200) NOT NULL,
    port INT NOT NULL,
    database_name VARCHAR(100) DEFAULT '',
    username VARCHAR(100) DEFAULT '',
    password VARCHAR(200) DEFAULT '',
    extra_params VARCHAR(500) DEFAULT '',
    status TINYINT DEFAULT 1,
    created_by VARCHAR(50) DEFAULT '',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_script_folder (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    folder_name VARCHAR(100) NOT NULL,
    parent_id BIGINT DEFAULT 0,
    layer VARCHAR(20) DEFAULT '',
    sort_order INT DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_script (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    folder_id BIGINT NOT NULL,
    script_name VARCHAR(200) NOT NULL,
    script_type VARCHAR(20) NOT NULL,
    database_name VARCHAR(100),
    content CLOB,
    description VARCHAR(500) DEFAULT '',
    created_by VARCHAR(50) DEFAULT '',
    updated_by VARCHAR(50) DEFAULT '',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    ds_project_code BIGINT,
    ds_workflow_code BIGINT,
    ds_task_code BIGINT,
    ds_schedule_id INT,
    schedule_cron VARCHAR(100),
    schedule_status VARCHAR(20) DEFAULT 'offline',
    timeout_seconds INT DEFAULT 0,
    retry_times INT DEFAULT 0,
    retry_interval INT DEFAULT 60,
    warning_type VARCHAR(20) DEFAULT 'NONE',
    task_type VARCHAR(32),
    model_desc CLOB,
    subject VARCHAR(64),
    sub_subject VARCHAR(64),
    alert_channel VARCHAR(64),
    alert_contact VARCHAR(256)
);

CREATE TABLE IF NOT EXISTS dn_script_version (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    script_id BIGINT NOT NULL,
    version INT NOT NULL DEFAULT 1,
    content CLOB,
    commit_msg VARCHAR(500),
    committed_by VARCHAR(50),
    committed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    version_type VARCHAR(16) DEFAULT 'save'
);

CREATE TABLE IF NOT EXISTS dn_sync_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_name VARCHAR(200) NOT NULL,
    source_ds_id BIGINT NOT NULL,
    source_db VARCHAR(100) NOT NULL,
    source_table VARCHAR(200) NOT NULL,
    target_db VARCHAR(100) NOT NULL DEFAULT 'ods',
    target_table VARCHAR(200) NOT NULL,
    sync_mode VARCHAR(20) DEFAULT 'full',
    partition_field VARCHAR(50) DEFAULT 'dt',
    datax_json CLOB,
    status TINYINT DEFAULT 1,
    created_by VARCHAR(50) DEFAULT '',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    ds_project_code BIGINT,
    ds_workflow_code BIGINT,
    ds_task_code BIGINT,
    ds_schedule_id INT,
    schedule_cron VARCHAR(64),
    schedule_status VARCHAR(16),
    timeout_seconds INT DEFAULT 0,
    retry_times INT DEFAULT 1,
    retry_interval INT DEFAULT 60,
    warning_type VARCHAR(16) DEFAULT 'FAILURE',
    alert_channel VARCHAR(64),
    alert_contact VARCHAR(256)
);

CREATE TABLE IF NOT EXISTS dn_task_execution (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    script_id BIGINT,
    sync_task_id BIGINT,
    task_type VARCHAR(20) NOT NULL,
    trigger_type VARCHAR(20) NOT NULL,
    ds_instance_id BIGINT,
    status VARCHAR(20) NOT NULL DEFAULT 'WAITING',
    start_time TIMESTAMP,
    end_time TIMESTAMP,
    duration INT DEFAULT 0,
    read_count BIGINT DEFAULT 0,
    write_count BIGINT DEFAULT 0,
    error_count BIGINT DEFAULT 0,
    log CLOB,
    executor VARCHAR(50) DEFAULT '',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_baseline (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    baseline_name VARCHAR(200) NOT NULL,
    description VARCHAR(500),
    commit_time TIME,
    priority INT DEFAULT 1,
    status VARCHAR(20) DEFAULT 'enabled',
    created_by VARCHAR(100) DEFAULT 'default',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_baseline_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    baseline_id BIGINT NOT NULL,
    task_id BIGINT NOT NULL,
    task_type VARCHAR(20) NOT NULL,
    task_name VARCHAR(200),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_table_comment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    table_meta_id BIGINT NOT NULL,
    content CLOB NOT NULL,
    created_by VARCHAR(100) DEFAULT 'default',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_task_dependency (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT NOT NULL,
    task_type VARCHAR(16) NOT NULL,
    upstream_task_id BIGINT NOT NULL,
    upstream_task_type VARCHAR(16) NOT NULL,
    dep_table VARCHAR(256)
);

CREATE TABLE IF NOT EXISTS dn_scheduler_run (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT NOT NULL,
    task_type VARCHAR(16) NOT NULL,
    run_date DATE NOT NULL,
    run_type VARCHAR(16) DEFAULT 'daily',
    batch_id VARCHAR(64),
    status INT DEFAULT 0,
    start_time TIMESTAMP,
    end_time TIMESTAMP,
    log CLOB,
    retry_count INT DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_quality_rule (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    rule_name VARCHAR(200) NOT NULL,
    rule_type VARCHAR(50) NOT NULL,
    datasource_id BIGINT NOT NULL,
    database_name VARCHAR(100) NOT NULL,
    table_name VARCHAR(200) NOT NULL,
    column_name VARCHAR(200),
    rule_config CLOB,
    custom_sql CLOB,
    severity VARCHAR(20) DEFAULT 'warning',
    status INT DEFAULT 1,
    schedule_cron VARCHAR(100),
    created_by VARCHAR(50),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_quality_run (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    rule_id BIGINT NOT NULL,
    run_status VARCHAR(20) NOT NULL,
    total_count BIGINT DEFAULT 0,
    pass_count BIGINT DEFAULT 0,
    fail_count BIGINT DEFAULT 0,
    pass_rate DECIMAL(5,2) DEFAULT 0,
    error_sample CLOB,
    exec_sql CLOB,
    duration_ms BIGINT DEFAULT 0,
    error_msg CLOB,
    started_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_table_meta (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    datasource_id BIGINT NOT NULL,
    database_name VARCHAR(100) NOT NULL,
    table_name VARCHAR(200) NOT NULL,
    table_comment VARCHAR(500),
    owner VARCHAR(50),
    tags VARCHAR(500),
    importance VARCHAR(20) DEFAULT 'normal',
    view_count INT DEFAULT 0,
    row_count BIGINT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_column_meta (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    table_meta_id BIGINT NOT NULL,
    ordinal_position INT,
    column_name VARCHAR(200) NOT NULL,
    data_type VARCHAR(200),
    is_nullable VARCHAR(16),
    column_comment VARCHAR(1000),
    business_name VARCHAR(200),
    business_desc VARCHAR(500),
    tags VARCHAR(500),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_metric (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    metric_name VARCHAR(200) NOT NULL,
    metric_code VARCHAR(100) NOT NULL,
    category VARCHAR(100),
    description CLOB,
    calc_formula CLOB,
    data_source VARCHAR(200),
    dimensions VARCHAR(500),
    unit VARCHAR(50),
    owner VARCHAR(50),
    status INT DEFAULT 1,
    tags VARCHAR(500),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_subject (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    parent_id BIGINT,
    layer VARCHAR(16) DEFAULT 'ALL',
    sort_order INT DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_group (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    group_name VARCHAR(64) NOT NULL,
    description VARCHAR(256),
    admin_user VARCHAR(64) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_group_member (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    group_id BIGINT NOT NULL,
    username VARCHAR(64) NOT NULL,
    role VARCHAR(16) DEFAULT 'member',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_alert_config (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    script_id BIGINT NOT NULL,
    alert_types VARCHAR(256) DEFAULT '[\"failure\"]',
    delay_threshold_min INT,
    quality_rule_ids VARCHAR(512),
    alert_scope VARCHAR(16) DEFAULT 'personal',
    group_id BIGINT,
    enabled TINYINT DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_table_favorite (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    database_name VARCHAR(100) NOT NULL,
    table_name VARCHAR(200) NOT NULL,
    created_by VARCHAR(100) DEFAULT 'default',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_search_history (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    database_name VARCHAR(100) NOT NULL,
    table_name VARCHAR(200) NOT NULL,
    created_by VARCHAR(100) DEFAULT 'default',
    searched_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_system_config (
    config_key VARCHAR(100) PRIMARY KEY,
    config_value CLOB,
    description VARCHAR(200),
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS dn_backfill_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT,
    task_type VARCHAR(32),
    task_name VARCHAR(200),
    start_date DATE,
    end_date DATE,
    total_days INT,
    completed INT,
    status VARCHAR(32),
    started_at TIMESTAMP,
    finished_at TIMESTAMP,
    created_by VARCHAR(50)
);

CREATE TABLE IF NOT EXISTS dn_backfill_instance (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    backfill_id BIGINT,
    run_date DATE,
    status VARCHAR(32),
    start_time TIMESTAMP,
    end_time TIMESTAMP,
    duration INT,
    log CLOB
);
