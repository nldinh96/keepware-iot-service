CREATE TABLE kepware_channels (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL UNIQUE,
    driver VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    properties_json TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE kepware_devices (
    id BIGSERIAL PRIMARY KEY,
    channel_id BIGINT NOT NULL REFERENCES kepware_channels(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    asset_code VARCHAR(100),
    driver VARCHAR(100) NOT NULL,
    device_model INT NOT NULL DEFAULT 0,
    device_id_string VARCHAR(100) NOT NULL DEFAULT '1',
    scan_mode_rate_ms INT NOT NULL DEFAULT 1000,
    data_collection BOOLEAN NOT NULL DEFAULT TRUE,
    description VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_device_channel_name UNIQUE (channel_id, name)
);

CREATE TABLE kepware_signal_groups (
    id BIGSERIAL PRIMARY KEY,
    device_id BIGINT NOT NULL REFERENCES kepware_devices(id) ON DELETE CASCADE,
    parent_group_id BIGINT REFERENCES kepware_signal_groups(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    description VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX uq_signal_group_root
    ON kepware_signal_groups(device_id, name)
    WHERE parent_group_id IS NULL;

CREATE UNIQUE INDEX uq_signal_group_nested
    ON kepware_signal_groups(device_id, parent_group_id, name)
    WHERE parent_group_id IS NOT NULL;

CREATE TABLE kepware_signals (
    id BIGSERIAL PRIMARY KEY,
    device_id BIGINT NOT NULL REFERENCES kepware_devices(id) ON DELETE CASCADE,
    group_id BIGINT REFERENCES kepware_signal_groups(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    tag_address VARCHAR(255) NOT NULL,
    data_type INT NOT NULL DEFAULT 5,
    read_write_access INT NOT NULL DEFAULT 1,
    scan_rate_ms INT NOT NULL DEFAULT 100,
    publish_mode VARCHAR(20) NOT NULL,
    deadband_percent DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    rest_exposed BOOLEAN NOT NULL DEFAULT TRUE,
    full_tag_path VARCHAR(512) NOT NULL UNIQUE,
    iot_item_name VARCHAR(512) NOT NULL,
    description VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE iot_gateway_agents (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL UNIQUE,
    agent_type VARCHAR(30) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    publish_type VARCHAR(30),
    publish_format VARCHAR(20),
    rate_ms INT,
    broker_url VARCHAR(255),
    topic VARCHAR(255),
    qos INT,
    port INT,
    use_https BOOLEAN,
    allow_anonymous BOOLEAN,
    enable_write_endpoint BOOLEAN,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE write_command_logs (
    id BIGSERIAL PRIMARY KEY,
    signal_id BIGINT REFERENCES kepware_signals(id) ON DELETE SET NULL,
    full_tag_path VARCHAR(512) NOT NULL,
    requested_value VARCHAR(255) NOT NULL,
    success BOOLEAN NOT NULL,
    reason VARCHAR(500),
    executed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
