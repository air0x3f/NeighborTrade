-- Application runtime grants: DML only, no DDL, no flyway_schema_history.
-- Run after V1-V8 have been applied. Adjust database/user/host for the environment.
-- Generated from the verified 43-table schema including approved V8 on 2026-12-05.

GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`account_association_appeals` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`account_association_cases` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`account_association_reexaminations` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`appeals` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`audit_logs` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`cancellation_requests` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`case_deadlines` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`case_decisions` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`categories` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`dispute_cases` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`evidence_links` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`evidences` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`notification_delivery_attempts` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`notifications` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`product_audits` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`product_images` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`products` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`punishment_action_logs` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`punishment_approvals` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`punishment_suspension_requests` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`punishments` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`reexaminations` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`reservation_snapshot_images` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`reservation_snapshots` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`reservations` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`reviews` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`roles` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`scheduled_tasks` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`trade_arrangements` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`user_roles` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`users` TO 'neighbortrade_app'@'127.0.0.1';

GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`cancellation_case_links` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`case_statements` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`case_contact_records` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`reservation_resolutions` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`business_calendar_releases` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`governance_windows` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`governance_window_events` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`governance_outcomes` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`exchange_proposals` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`exchange_snapshots` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`exchange_snapshot_images` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`business_calendar_dates` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`reservation_waitlist` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`trade_handover_events` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`reservation_bundles` TO 'neighbortrade_app'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`reservation_bundle_items` TO 'neighbortrade_app'@'127.0.0.1';
