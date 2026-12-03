ALTER TABLE wallet_relying_party
    DROP INDEX idx_wrp_active_created_id,
    DROP COLUMN active;
