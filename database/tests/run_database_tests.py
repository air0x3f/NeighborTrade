from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

parser = argparse.ArgumentParser(
    description="NeighborTrade database design test suite. "
                "It resets a dedicated *_test database and runs V1-V7 plus assertions."
)
parser.add_argument("--mysql", default=os.environ.get("MYSQL_BIN", "mysql"),
                    help="mysql client executable (default: MYSQL_BIN or mysql)")
parser.add_argument("--host", default=os.environ.get("MYSQL_HOST", "127.0.0.1"))
parser.add_argument("--port", default=os.environ.get("MYSQL_PORT", "3306"))
parser.add_argument("--user", default=os.environ.get("MYSQL_USER", "root"))
parser.add_argument("--password", default=None,
                    help="prefer MYSQL_PASSWORD env; command-line password may leak into shell history")
parser.add_argument("--database", default="neighbortrade_test",
                    help="dedicated test database; must end with _test")
parser.add_argument("--log", default=str(ROOT / "docs" / "database" / "functional-test-log.txt"))
parser.add_argument("--reset", action="store_true",
                    help="required: DROP/CREATE the dedicated test database")
ARGS = parser.parse_args()

if not ARGS.reset:
    parser.error("--reset is required; this suite drops and recreates the test database")
if not re.fullmatch(r"[A-Za-z0-9_]+_test", ARGS.database):
    parser.error("refusing to run: --database must match [A-Za-z0-9_]+_test")
if ARGS.database.lower() in {"mysql", "sys", "performance_schema", "information_schema", "neighbortrade"}:
    parser.error("refusing to run against a reserved/production database name")

DB = ARGS.database
MYSQL = ARGS.mysql
LOG = Path(ARGS.log)
PASSWORD = ARGS.password if ARGS.password is not None else os.environ.get("MYSQL_PASSWORD", "")
CHILD_ENV = os.environ.copy()
if PASSWORD:
    # MYSQL_PWD is passed only to the child mysql process; it is not printed.
    CHILD_ENV["MYSQL_PWD"] = PASSWORD

BASE = [
    MYSQL,
    "--protocol=TCP",
    "-h", ARGS.host,
    "-P", str(ARGS.port),
    "-u", ARGS.user,
    "--default-character-set=utf8mb4",
    DB,
    "-N",
    "-B",
]

pass_count = 0
fail_count = 0
records: list[str] = []
backend_pending = [
    "48 小时到期由调度任务进入 PLATFORM_REVIEW，且不得自动写 CANCELLED",
    "24 小时/40 小时提醒在正确时间各发送一次，依赖 scheduled_tasks 幂等执行",
    "case_deadlines.started_at 必须等于 notifications.sent_at，由服务层事务复制",
    "同一申诉的相同证据/理由不得反复提交，由服务层做规范化指纹和人工审核",
    "重新审查审核人员独立于原决定人/原调查人，数据库只能约束其不同于申请人",
    "处罚暂停范围必须是原处罚范围的子集，且不得解除 LOGIN/ACCOUNT 等独立安全限制",
    "暂停到期自动结束、申诉结束后恢复/调整/撤销处罚，由调度任务和服务层完成",
    "原处罚决定人快照必须等于 punishments.created_by，由服务层写入",
    "预约/撤销/暂停等业务状态迁移合法性，由后端状态机保证",
]
concurrency_pending = [
    "两个后端事务同时为同一商品创建预约时的商品行锁竞争（需要真实服务层并发测试）",
    "两个管理员同时审批同一暂停申请时的行锁和幂等（需要真实服务层并发测试）",
]


def log(text: str = "") -> None:
    print(text)
    records.append(text)


def run_sql(sql: str):
    return subprocess.run(
        BASE + ["-e", sql],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        env=CHILD_ENV,
    )


def scalar(sql: str) -> str:
    p = run_sql(sql)
    if p.returncode != 0:
        raise RuntimeError(p.stderr.strip())
    return p.stdout.strip()


def ok(label: str, sql: str) -> None:
    global pass_count, fail_count
    p = run_sql(sql)
    if p.returncode == 0:
        pass_count += 1
        log(f"PASS  {label}")
    else:
        fail_count += 1
        log(f"FAIL  {label} (expected success)")
        log("      " + (p.stderr.strip().replace("\n", " | ")[:500]))


def rejected(label: str, sql: str, code: int | None = None) -> None:
    global pass_count, fail_count
    p = run_sql(sql)
    good = p.returncode != 0 and (code is None or f"ERROR {code}" in p.stderr)
    if good:
        pass_count += 1
        log(f"PASS  {label} (rejected {code or 'as expected'})")
    else:
        fail_count += 1
        log(f"FAIL  {label} (expected rejection {code})")
        log("      " + (p.stderr.strip().replace("\n", " | ")[:500]))


def rejected_contains(label: str, sql: str, code: int, fragment: str) -> None:
    global pass_count, fail_count
    p = run_sql(sql)
    good = p.returncode != 0 and f"ERROR {code}" in p.stderr and fragment in p.stderr
    if good:
        pass_count += 1
        log(f"PASS  {label} (rejected {code}, contains {fragment})")
    else:
        fail_count += 1
        log(f"FAIL  {label} (expected {code} containing {fragment})")
        log("      " + (p.stderr.strip().replace("\n", " | ")[:500]))


def check(label: str, condition: bool, detail: str = "") -> None:
    global pass_count, fail_count
    if condition:
        pass_count += 1
        log(f"PASS  {label}" + (f" [{detail}]" if detail else ""))
    else:
        fail_count += 1
        log(f"FAIL  {label}" + (f" [{detail}]" if detail else ""))


def run_file(path: Path) -> int:
    with path.open("rb") as fh:
        p = subprocess.run(
            BASE,
            stdin=fh,
            capture_output=True,
            env=CHILD_ENV,
        )
    if p.returncode != 0:
        raise RuntimeError(f"migration failed: {path.name}: {p.stderr.decode('utf-8', 'replace')}")
    return p.returncode


def run_concurrent_pair(sql_a: str, sql_b: str):
    p1 = subprocess.Popen(BASE + ["-e", sql_a], stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, env=CHILD_ENV)
    p2 = subprocess.Popen(BASE + ["-e", sql_b], stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, env=CHILD_ENV)
    _, err1 = p1.communicate(timeout=20)
    _, err2 = p2.communicate(timeout=20)
    return p1.returncode, p2.returncode, err1.decode("utf-8", "replace"), err2.decode("utf-8", "replace")


def main() -> int:
    log("NeighborTrade database test log")
    log("Environment: mysql client, not Flyway; dedicated test database only.")
    log(f"Database: {DB}")
    log("")

    # Fresh schema; --reset and *_test are enforced by argparse.
    p = subprocess.run(
        [
            MYSQL, "--protocol=TCP",
            "-h", ARGS.host, "-P", str(ARGS.port), "-u", ARGS.user,
            "--default-character-set=utf8mb4", "-e",
            f"DROP DATABASE IF EXISTS `{DB}`; CREATE DATABASE `{DB}` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;",
        ],
        capture_output=True,
        text=True,
        env=CHILD_ENV,
    )
    if p.returncode != 0:
        raise RuntimeError(p.stderr)
    for f in sorted((ROOT / "database" / "migration").glob("V*.sql")):
        run_file(f)
    log("MIGRATIONS: V1-V7 executed successfully (7/7)")
    log(f"MySQL server version: {scalar('SELECT VERSION();')}")
    log("")

    # Seed
    ok("seed users", """
INSERT INTO users (id, username, email, password_hash, display_name) VALUES
(1000001, 'seller', 'seller@example.test', 'test-only-not-a-real-hash', 'Seller'),
(1000002, 'buyer1', 'buyer1@example.test', 'test-only-not-a-real-hash', 'Buyer One'),
(1000003, 'buyer2', 'buyer2@example.test', 'test-only-not-a-real-hash', 'Buyer Two'),
(1000004, 'admin1', 'admin1@example.test', 'test-only-not-a-real-hash', 'Admin One'),
(1000005, 'admin2', 'admin2@example.test', 'test-only-not-a-real-hash', 'Admin Two'),
(1000006, 'auditor', 'auditor@example.test', 'test-only-not-a-real-hash', 'Auditor'),
(1000007, 'admin3', 'admin3@example.test', 'test-only-not-a-real-hash', 'Admin Three');
""")
    ok("seed products", """
INSERT INTO products (id, seller_id, category_id, title, description, price, condition_code, province_code, city_code, district_code, location_text, audit_status, listing_status) VALUES
(2000001, 1000001, 1001, 'Test Product One', 'Test description one', 100.00, 'GOOD', '110000', '110100', '110101', 'Beijing', 'APPROVED', 'LISTED'),
(2000002, 1000001, 1001, 'Test Product Two', 'Test description two', 200.00, 'LIKE_NEW', '110000', '110100', '110101', 'Beijing', 'APPROVED', 'LISTED'),
(2000003, 1000001, 1002, 'Test Product Images', 'Image test', 50.00, 'FAIR', '110000', '110100', '110101', 'Beijing', 'APPROVED', 'LISTED');
""")
    ok("seed product audit", """
INSERT INTO product_audits (id, product_id, auditor_id, audit_round, decision, audit_note, product_updated_at)
VALUES (3000100, 2000001, 1000006, 1, 'APPROVED', 'Approved in test', UTC_TIMESTAMP(3));
""")

    # Structure
    check("31 tables exist", scalar("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE();") == "31")
    check("31 primary keys", scalar("SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND constraint_type='PRIMARY KEY';") == "31")
    check("8 generated columns", scalar("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND generation_expression <> '';") == "8")
    check("73 foreign keys", scalar("SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE();") == "73")
    check("156 CHECK constraints", scalar("SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND constraint_type='CHECK';") == "156")
    check("no AUTO_INCREMENT", scalar("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND extra LIKE '%auto_increment%';") == "0")
    check("all FKs RESTRICT", scalar("SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND delete_rule <> 'RESTRICT';") == "0")
    check("31 suspension/reexam tables present",
          scalar("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('punishment_suspension_requests','reexaminations','account_association_reexaminations');") == "3")
    check("suspension composite unique key exists", scalar(
        "SELECT COUNT(*) FROM information_schema.statistics "
        "WHERE table_schema=DATABASE() AND table_name='punishment_suspension_requests' "
        "AND index_name='uk_punishment_suspension_id_punishment';") == "2")
    check("action log composite FK uses two columns", scalar(
        "SELECT COUNT(*) FROM information_schema.key_column_usage "
        "WHERE table_schema=DATABASE() AND table_name='punishment_action_logs' "
        "AND constraint_name='fk_punishment_action_logs_suspension';") == "2")

    # Images regression
    ok("first cover image accepted", """
INSERT INTO product_images (id, product_id, object_key, mime_type, file_size_bytes, sort_order, is_cover)
VALUES (3000001, 2000003, 'products/2000003/cover.jpg', 'image/jpeg', 1024, 1, 1);
""")
    rejected("second cover image rejected", """
INSERT INTO product_images (id, product_id, object_key, mime_type, file_size_bytes, sort_order, is_cover)
VALUES (3000002, 2000003, 'products/2000003/second.jpg', 'image/jpeg', 1024, 2, 1);
""", 1062)
    ok("non-cover image accepted", """
INSERT INTO product_images (id, product_id, object_key, mime_type, file_size_bytes, sort_order, is_cover)
VALUES (3000003, 2000003, 'products/2000003/plain.jpg', 'image/jpeg', 1024, 2, 0);
""")

    # Reservations and cancellation
    ok("reservation 1 pending", """
INSERT INTO reservations (id, product_id, buyer_id, seller_id, status, respond_by_at)
VALUES (4000001, 2000001, 1000002, 1000001, 'PENDING', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 24 HOUR));
""")
    rejected("second active reservation rejected", """
INSERT INTO reservations (id, product_id, buyer_id, seller_id, status, respond_by_at)
VALUES (4000006, 2000001, 1000002, 1000001, 'PENDING', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 24 HOUR));
""", 1062)
    ok("close first reservation as EXPIRED", """
UPDATE reservations SET status='EXPIRED', closed_at=UTC_TIMESTAMP(3), close_reason='test expiry' WHERE id=4000001;
""")
    ok("history reservation after release accepted", """
INSERT INTO reservations (id, product_id, buyer_id, seller_id, status, respond_by_at)
VALUES (4000002, 2000001, 1000002, 1000001, 'PENDING', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 24 HOUR));
""")
    rejected("third active reservation rejected", """
INSERT INTO reservations (id, product_id, buyer_id, seller_id, status, respond_by_at)
VALUES (4000003, 2000001, 1000003, 1000001, 'PENDING', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 24 HOUR));
""", 1062)
    ok("reservation accepts", """
UPDATE reservations SET status='ACCEPTED', responded_at=UTC_TIMESTAMP(3), accepted_at=UTC_TIMESTAMP(3) WHERE id=4000002;
""")
    ok("reservation enters CANCEL_PENDING", """
UPDATE reservations SET status='CANCEL_PENDING' WHERE id=4000002;
""")

    ok("sent cancellation notification", """
INSERT INTO notifications (id, recipient_id, business_type, business_id, notification_type, title, content, delivery_status, sent_at, dedupe_key)
VALUES (7800001, 1000001, 'CANCELLATION_REQUEST', 5000001, 'CANCELLATION_REQUESTED', 'Cancellation request', 'Please respond', 'SENT', UTC_TIMESTAMP(3), 'dedupe-cancel-001');
""")
    ok("first pending cancellation with successful notice", """
INSERT INTO cancellation_requests (id, reservation_id, requested_by, reservation_status_before, status, request_reason, notice_notification_id)
VALUES (5000001, 4000002, 1000002, 'ACCEPTED', 'PENDING', 'Change of plan', 7800001);
""")
    rejected("second pending cancellation rejected", """
INSERT INTO cancellation_requests (id, reservation_id, requested_by, reservation_status_before, status, request_reason)
VALUES (5000002, 4000002, 1000001, 'ACCEPTED', 'PENDING', 'Another reason');
""", 1062)
    ok("failed notification record", """
INSERT INTO notifications (id, recipient_id, business_type, business_id, notification_type, title, content, delivery_status, sent_at, dedupe_key)
VALUES (7800002, 1000001, 'CANCELLATION_REQUEST', 5000002, 'CANCELLATION_REQUESTED', 'Failed', 'Delivery failed', 'FAILED', NULL, 'dedupe-cancel-002');
""")
    check("failed notification has no successful id", scalar("SELECT COUNT(*) FROM notifications WHERE id=7800002 AND successful_notification_id IS NULL;") == "1")
    ok("reject cancellation by other party", """
UPDATE cancellation_requests SET status='REJECTED', responded_by=1000001, responded_at=UTC_TIMESTAMP(3), resolution_note='Rejected in test' WHERE id=5000001;
""")
    ok("restore reservation to ACCEPTED", """
UPDATE reservations SET status='ACCEPTED' WHERE id=4000002;
""")
    rejected("failed notice cannot be used by cancellation", """
INSERT INTO cancellation_requests (id, reservation_id, requested_by, reservation_status_before, status, request_reason, notice_notification_id)
VALUES (5000003, 4000002, 1000002, 'ACCEPTED', 'PENDING', 'Failed notice', 7800002);
""", 1452)

    # Trade arrangements
    ok("trade arrangement v1 confirmed", """
INSERT INTO trade_arrangements (id, reservation_id, version_no, status, trade_method, handover_location, is_key_change, created_by, confirmed_at)
VALUES (5100001, 4000002, 1, 'CONFIRMED', 'OTHER', 'Test place', 0, 1000001, UTC_TIMESTAMP(3));
""")
    rejected("duplicate trade arrangement version rejected", """
INSERT INTO trade_arrangements (id, reservation_id, version_no, status, trade_method, handover_location, is_key_change, created_by, confirmed_at)
VALUES (5100002, 4000002, 1, 'PENDING_CONFIRMATION', 'OTHER', 'Test place', 1, 1000001, NULL);
""", 1062)
    rejected("second confirmed version rejected while first active", """
INSERT INTO trade_arrangements (id, reservation_id, version_no, status, trade_method, handover_location, is_key_change, created_by, buyer_confirmed_at, seller_confirmed_at, confirmed_at)
VALUES (5100003, 4000002, 2, 'CONFIRMED', 'OTHER', 'Test place', 1, 1000001, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));
""", 1062)
    ok("supersede old confirmed version", """
UPDATE trade_arrangements SET status='SUPERSEDED', superseded_at=UTC_TIMESTAMP(3) WHERE id=5100001;
""")
    ok("trade arrangement v2 confirmed", """
INSERT INTO trade_arrangements (id, reservation_id, version_no, status, trade_method, handover_location, is_key_change, created_by, buyer_confirmed_at, seller_confirmed_at, confirmed_at)
VALUES (5100003, 4000002, 2, 'CONFIRMED', 'OTHER', 'Test place', 1, 1000001, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));
""")

    # Reviews
    ok("complete reservation", """
UPDATE reservations SET status='COMPLETED', responded_at=UTC_TIMESTAMP(3), accepted_at=UTC_TIMESTAMP(3), closed_at=UTC_TIMESTAMP(3) WHERE id=4000002;
""")
    ok("buyer review accepted", """
INSERT INTO reviews (id, reservation_id, reviewer_id, reviewee_id, rating, content)
VALUES (6000001, 4000002, 1000002, 1000001, 5, 'Good trade');
""")
    rejected("duplicate buyer review rejected", """
INSERT INTO reviews (id, reservation_id, reviewer_id, reviewee_id, rating, content)
VALUES (6000002, 4000002, 1000002, 1000001, 4, 'Duplicate');
""", 1062)
    ok("seller review accepted", """
INSERT INTO reviews (id, reservation_id, reviewer_id, reviewee_id, rating, content)
VALUES (6000003, 4000002, 1000001, 1000002, 4, 'Good buyer');
""")

    # Dispute and evidence
    ok("create dispute case", """
INSERT INTO dispute_cases (id, case_no, reservation_id, opened_by, dispute_type, status, title, description)
VALUES (7000001, 'CASE-FIX-001', 4000002, 1000002, 'TRANSACTION', 'OPEN', 'Test dispute', 'Test dispute description');
""")
    ok("buyer decision accepted", """
INSERT INTO case_decisions (id, dispute_case_id, subject_role, subject_user_id, decision_round, responsibility_result, decision_text, is_final, decided_by)
VALUES (7100001, 7000001, 'BUYER', 1000002, 1, 'NO_VIOLATION', 'Buyer not responsible', 1, 1000006);
""")
    rejected("duplicate buyer decision rejected", """
INSERT INTO case_decisions (id, dispute_case_id, subject_role, subject_user_id, decision_round, responsibility_result, decision_text, is_final, decided_by)
VALUES (7100004, 7000001, 'BUYER', 1000002, 1, 'VIOLATION', 'Duplicate', 1, 1000006);
""", 1062)
    ok("seller decision accepted", """
INSERT INTO case_decisions (id, dispute_case_id, subject_role, subject_user_id, decision_round, responsibility_result, decision_text, is_final, decided_by)
VALUES (7100002, 7000001, 'SELLER', 1000001, 1, 'VIOLATION', 'Seller responsible', 1, 1000006);
""")
    ok("new seller decision round 2", """
INSERT INTO case_decisions (id, dispute_case_id, subject_role, subject_user_id, decision_round, responsibility_result, decision_text, is_final, decided_by)
VALUES (7100003, 7000001, 'SELLER', 1000001, 2, 'NO_VIOLATION', 'Overturned decision', 1, 1000006);
""")
    ok("dispute evidence accepted", """
INSERT INTO evidences (id, dispute_case_id, submitter_id, source_type, object_key, mime_type, file_size_bytes, description)
VALUES (7200001, 7000001, 1000002, 'USER_UPLOAD', 'evidence/case-001/chat.png', 'image/png', 2048, 'Chat screenshot');
""")
    ok("create account association case", """
INSERT INTO account_association_cases (id, case_no, primary_user_id, suspected_user_id, status, allegation_reason, opened_by)
VALUES (7300001, 'ASSOC-FIX-001', 1000002, 1000003, 'OPEN', 'Shared device signal only', 1000004);
""")
    rejected("evidence with both owners rejected", """
INSERT INTO evidences (id, dispute_case_id, account_association_case_id, submitter_id, source_type, object_key, mime_type, file_size_bytes)
VALUES (7200002, 7000001, 7300001, 1000002, 'USER_UPLOAD', 'evidence/both.png', 'image/png', 2048);
""", 3819)
    rejected("evidence with no owner rejected", """
INSERT INTO evidences (id, submitter_id, source_type, object_key, mime_type, file_size_bytes)
VALUES (7200003, 1000002, 'USER_UPLOAD', 'evidence/none.png', 'image/png', 2048);
""", 3819)
    ok("association evidence accepted", """
INSERT INTO evidences (id, account_association_case_id, submitter_id, source_type, object_key, mime_type, file_size_bytes)
VALUES (7200004, 7300001, 1000004, 'PLATFORM_RECORD', 'evidence/assoc/device.json', 'application/json', 1024);
""")
    ok("evidence link accepted", """
INSERT INTO evidence_links (id, evidence_id, target_type, target_id, linked_by)
VALUES (7210001, 7200001, 'CASE_DECISION', 7100002, 1000006);
""")
    rejected("invalid evidence target type rejected", """
INSERT INTO evidence_links (id, evidence_id, target_type, target_id, linked_by)
VALUES (7210002, 7200001, 'UNKNOWN_TARGET', 7100002, 1000006);
""", 3819)
    ok("appeal accepted", """
INSERT INTO appeals (id, appeal_no, case_decision_id, appellant_id, reason, status)
VALUES (7400001, 'APPEAL-FIX-001', 7100002, 1000001, 'Decision is wrong', 'SUBMITTED');
""")
    rejected("second appeal for same decision rejected", """
INSERT INTO appeals (id, appeal_no, case_decision_id, appellant_id, reason, status)
VALUES (7400002, 'APPEAL-FIX-002', 7100002, 1000001, 'Duplicate appeal', 'SUBMITTED');
""", 1062)

    # Ordinary reexamination, multiple rounds
    ok("ordinary reexamination round 1 pending", """
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7500001, 7400001, 7100002, 1, 1000001, 'New evidence found', 'Previously unseen chat record', 'PENDING');
""")
    rejected("same appeal cannot have two active reexaminations", """
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7500002, 7400001, 7100002, 2, 1000001, 'Another application', 'Second evidence', 'PENDING');
""", 1062)
    ok("complete ordinary reexamination round 1", """
UPDATE reexaminations
SET status='COMPLETED', reviewer_id=1000005,
    started_at=UTC_TIMESTAMP(3), completed_at=UTC_TIMESTAMP(3),
    review_basis='Independent review', review_result='OVERTURN',
    result_summary='Seller not responsible', result_decision_id=7100003
WHERE id=7500001;
""")
    ok("ordinary reexamination round 2 pending after round 1 complete", """
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7500003, 7400001, 7100003, 2, 1000001, 'Second review request', 'Another new evidence item', 'PENDING');
""")
    rejected("duplicate ordinary reexamination round rejected", """
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7500004, 7400001, 7100002, 1, 1000001, 'Duplicate round', 'Duplicate evidence', 'PENDING');
""", 1062)
    rejected("third active ordinary reexamination rejected", """
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7500005, 7400001, 7100003, 3, 1000001, 'Third active', 'Third evidence', 'PENDING');
""", 1062)
    rejected("ordinary reexamination reviewer cannot be applicant", """
UPDATE reexaminations
SET status='IN_PROGRESS', reviewer_id=1000001, started_at=UTC_TIMESTAMP(3), review_basis='Self review'
WHERE id=7500003;
""", 3819)
    ok("ordinary reexamination round 2 in progress with independent reviewer", """
UPDATE reexaminations
SET status='IN_PROGRESS', reviewer_id=1000005, started_at=UTC_TIMESTAMP(3), review_basis='Independent check'
WHERE id=7500003;
""")
    ok("complete ordinary reexamination round 2 with uphold", """
UPDATE reexaminations
SET status='COMPLETED', completed_at=UTC_TIMESTAMP(3), review_result='UPHOLD',
    result_summary='Original decision upheld'
WHERE id=7500003;
""")
    rejected("duplicate ordinary round rejected when no active record exists", """
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7500008, 7400001, 7100002, 1, 1000001, 'Duplicate completed round', 'Duplicate evidence', 'PENDING');
""", 1062)
    rejected("ordinary reexamination requires new evidence text", """
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7500006, 7400001, 7100003, 3, 1000001, 'No new evidence', '', 'PENDING');
""", 3819)
    rejected("overturn must reference a new decision", """
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status, reviewer_id, review_basis, review_result, result_summary, started_at, completed_at)
VALUES (7500007, 7400001, 7100003, 60, 1000001, 'Overturn test', 'Evidence for overturn test', 'COMPLETED', 1000005, 'Basis', 'OVERTURN', 'Summary', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));
""", 3819)
    check("two ordinary reexamination rounds retained", scalar("SELECT COUNT(*) FROM reexaminations WHERE appeal_id=7400001;") == "2")
    check("ordinary reexamination round history is 1 and 2", scalar("SELECT GROUP_CONCAT(reexamination_round ORDER BY reexamination_round) FROM reexaminations WHERE appeal_id=7400001;") == "1,2")

    # Account association reexamination, multiple rounds
    ok("account association appeal", """
INSERT INTO account_association_appeals (id, appeal_no, association_case_id, appellant_id, reason, status)
VALUES (7450001, 'ASSOC-APPEAL-FIX-001', 7300001, 1000002, 'Association is wrong', 'SUBMITTED');
""")
    ok("account reexamination round 1 pending", """
INSERT INTO account_association_reexaminations (id, appeal_id, association_case_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7550001, 7450001, 7300001, 1, 1000002, 'New device evidence', 'Device ownership record', 'PENDING');
""")
    rejected("same account appeal cannot have two active reexaminations", """
INSERT INTO account_association_reexaminations (id, appeal_id, association_case_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7550002, 7450001, 7300001, 2, 1000002, 'Another application', 'Second evidence', 'PENDING');
""", 1062)
    ok("complete account reexamination round 1", """
UPDATE account_association_reexaminations
SET status='COMPLETED', reviewer_id=1000005,
    started_at=UTC_TIMESTAMP(3), completed_at=UTC_TIMESTAMP(3),
    review_basis='Independent account review', review_result='UPHOLD',
    result_summary='Association upheld'
WHERE id=7550001;
""")
    ok("account reexamination round 2 pending", """
INSERT INTO account_association_reexaminations (id, appeal_id, association_case_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7550003, 7450001, 7300001, 2, 1000002, 'Second review request', 'New account evidence', 'PENDING');
""")
    rejected("duplicate account reexamination round rejected", """
INSERT INTO account_association_reexaminations (id, appeal_id, association_case_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7550004, 7450001, 7300001, 1, 1000002, 'Duplicate round', 'Duplicate evidence', 'PENDING');
""", 1062)
    rejected("account reexamination reviewer cannot be applicant", """
UPDATE account_association_reexaminations
SET status='IN_PROGRESS', reviewer_id=1000002, started_at=UTC_TIMESTAMP(3), review_basis='Self review'
WHERE id=7550003;
""", 3819)
    ok("account reexamination round 2 in progress", """
UPDATE account_association_reexaminations
SET status='IN_PROGRESS', reviewer_id=1000005, started_at=UTC_TIMESTAMP(3), review_basis='Independent account check'
WHERE id=7550003;
""")
    ok("complete account reexamination round 2 with overturn", """
UPDATE account_association_reexaminations
SET status='COMPLETED', completed_at=UTC_TIMESTAMP(3), review_result='OVERTURN',
    result_summary='Association overturned'
WHERE id=7550003;
""")
    rejected("duplicate account round rejected when no active record exists", """
INSERT INTO account_association_reexaminations (id, appeal_id, association_case_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7550008, 7450001, 7300001, 1, 1000002, 'Duplicate completed round', 'Duplicate evidence', 'PENDING');
""", 1062)
    check("two account reexamination rounds retained", scalar("SELECT COUNT(*) FROM account_association_reexaminations WHERE appeal_id=7450001;") == "2")

    # Punishment initial approval and suspension
    ok("permanent punishment accepted", """
INSERT INTO punishments (id, user_id, punishment_type, reason, scope_code, is_permanent, status, start_at, end_at, created_by)
VALUES (7600001, 1000003, 'PERMANENT_BAN', 'Serious violation', 'ACCOUNT', 1, 'PENDING_APPROVAL', UTC_TIMESTAMP(3), NULL, 1000004);
""")
    ok("initial permanent approval pending", """
INSERT INTO punishment_approvals (id, punishment_id, proposed_by, proposal_basis, review_decision)
VALUES (7700001, 7600001, 1000004, 'Evidence supports ban', 'PENDING');
""")
    rejected("same admin cannot review permanent punishment", """
UPDATE punishment_approvals SET reviewed_by=1000004, reviewed_at=UTC_TIMESTAMP(3), review_basis='Self review', review_decision='APPROVED' WHERE id=7700001;
""", 3819)
    ok("different admin approves permanent punishment", """
UPDATE punishment_approvals SET reviewed_by=1000005, reviewed_at=UTC_TIMESTAMP(3), review_basis='Independent review', review_decision='APPROVED' WHERE id=7700001;
""")
    ok("activate permanent punishment", """
UPDATE punishments SET status='ACTIVE' WHERE id=7600001;
""")
    rejected("temporary punishment requires end time", """
INSERT INTO punishments (id, user_id, punishment_type, reason, scope_code, is_permanent, status, start_at, end_at, created_by)
VALUES (7600002, 1000003, 'TEMPORARY_SUSPENSION', 'Temporary', 'TRADING', 0, 'PENDING_APPROVAL', UTC_TIMESTAMP(3), NULL, 1000004);
""", 3819)
    rejected("permanent punishment rejects end time", """
INSERT INTO punishments (id, user_id, punishment_type, reason, scope_code, is_permanent, status, start_at, end_at, created_by)
VALUES (7600003, 1000003, 'PERMANENT_BAN', 'Permanent', 'ACCOUNT', 1, 'PENDING_APPROVAL', UTC_TIMESTAMP(3), DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 30 DAY), 1000004);
""", 3819)
    ok("second punishment for log cross-check", """
INSERT INTO punishments (id, user_id, punishment_type, reason, scope_code, is_permanent, status, start_at, end_at, created_by)
VALUES (7600004, 1000003, 'PERMANENT_BAN', 'Second punishment for cross-check', 'ACCOUNT', 1, 'ACTIVE', UTC_TIMESTAMP(3), NULL, 1000004);
""")

    ok("suspension request by original decider accepted", """
INSERT INTO punishment_suspension_requests
(id, punishment_id, punishment_decider_id, requested_by, request_reason, scope_codes, status)
VALUES (7900001, 7600001, 1000004, 1000004, 'Temporary access restoration', JSON_ARRAY('TRADING'), 'PENDING');
""")
    rejected("second open suspension for same punishment rejected", """
INSERT INTO punishment_suspension_requests
(id, punishment_id, punishment_decider_id, requested_by, request_reason, scope_codes, status)
VALUES (7900002, 7600001, 1000004, 1000005, 'Second suspension', JSON_ARRAY('LISTING'), 'PENDING');
""", 1062)
    rejected("original decider cannot approve own suspension", """
UPDATE punishment_suspension_requests
SET status='APPROVED', reviewed_by=1000004, reviewed_at=UTC_TIMESTAMP(3), review_reason='Self approval',
    approved_start_at=DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 MINUTE),
    approved_end_at=DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 1 HOUR)
WHERE id=7900001;
""", 3819)
    ok("different admin approves suspension", """
UPDATE punishment_suspension_requests
SET status='APPROVED', reviewed_by=1000005, reviewed_at=UTC_TIMESTAMP(3), review_reason='Independent approval',
    approved_start_at=DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 MINUTE),
    approved_end_at=DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 1 HOUR)
WHERE id=7900001;
""")
    ok("suspension becomes ACTIVE", """
UPDATE punishment_suspension_requests
SET status='ACTIVE', actual_started_at=UTC_TIMESTAMP(3)
WHERE id=7900001;
""")
    ok("suspension completes", """
UPDATE punishment_suspension_requests
SET status='COMPLETED', actual_ended_at=UTC_TIMESTAMP(3), end_reason='Restored after review'
WHERE id=7900001;
""")
    rejected("suspension scope cannot be empty", """
INSERT INTO punishment_suspension_requests
(id, punishment_id, punishment_decider_id, requested_by, request_reason, scope_codes, status)
VALUES (7900003, 7600001, 1000004, 1000005, 'Empty scope', JSON_ARRAY(), 'PENDING');
""", 3819)
    rejected("suspension scope cannot be ALL", """
INSERT INTO punishment_suspension_requests
(id, punishment_id, punishment_decider_id, requested_by, request_reason, scope_codes, status)
VALUES (7900003, 7600001, 1000004, 1000005, 'All scope', JSON_ARRAY('ALL'), 'PENDING');
""", 3819)
    ok("suspension explicit scope accepted", """
INSERT INTO punishment_suspension_requests
(id, punishment_id, punishment_decider_id, requested_by, request_reason, scope_codes, status)
VALUES (7900003, 7600001, 1000004, 1000005, 'Listing and trading only', JSON_ARRAY('LISTING', 'TRADING'), 'PENDING');
""")
    ok("reject suspension request", """
UPDATE punishment_suspension_requests
SET status='REJECTED', reviewed_by=1000007, reviewed_at=UTC_TIMESTAMP(3), review_reason='Not enough evidence'
WHERE id=7900003;
""")
    ok("suspension request by third admin accepted", """
INSERT INTO punishment_suspension_requests
(id, punishment_id, punishment_decider_id, requested_by, request_reason, scope_codes, status)
VALUES (7900004, 7600001, 1000004, 1000007, 'Third-party request', JSON_ARRAY('COMMUNICATION'), 'PENDING');
""")
    rejected("decider cannot approve suspension requested by another admin", """
UPDATE punishment_suspension_requests
SET status='APPROVED', reviewed_by=1000004, reviewed_at=UTC_TIMESTAMP(3), review_reason='Decider approval',
    approved_start_at=UTC_TIMESTAMP(3),
    approved_end_at=DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 1 HOUR)
WHERE id=7900004;
""", 3819)
    ok("independent admin rejects third-party suspension", """
UPDATE punishment_suspension_requests
SET status='REJECTED', reviewed_by=1000005, reviewed_at=UTC_TIMESTAMP(3), review_reason='Rejected independently'
WHERE id=7900004;
""")
    ok("suspension with missing end rejected at approval", """
INSERT INTO punishment_suspension_requests
(id, punishment_id, punishment_decider_id, requested_by, request_reason, scope_codes, status)
VALUES (7900005, 7600001, 1000004, 1000004, 'Expiry test', JSON_ARRAY('TRADING'), 'PENDING');
""")
    rejected("approved suspension requires start and end", """
UPDATE punishment_suspension_requests
SET status='APPROVED', reviewed_by=1000005, reviewed_at=UTC_TIMESTAMP(3), review_reason='Approved',
    approved_start_at=UTC_TIMESTAMP(3), approved_end_at=NULL
WHERE id=7900005;
""", 3819)
    ok("approved suspension with start and end", """
UPDATE punishment_suspension_requests
SET status='APPROVED', reviewed_by=1000005, reviewed_at=UTC_TIMESTAMP(3), review_reason='Approved',
    approved_start_at=DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 MINUTE),
    approved_end_at=DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 1 HOUR)
WHERE id=7900005;
""")
    ok("suspension active before expiry", """
UPDATE punishment_suspension_requests
SET status='ACTIVE', actual_started_at=UTC_TIMESTAMP(3)
WHERE id=7900005;
""")
    ok("suspension expired record with actual end", """
UPDATE punishment_suspension_requests
SET status='EXPIRED', actual_ended_at=UTC_TIMESTAMP(3), end_reason='Approved end time reached'
WHERE id=7900005;
""")
    ok("suspension action log requested", """
INSERT INTO punishment_action_logs (id, punishment_id, suspension_request_id, action_type, actor_type, actor_id, reason, previous_status, new_status)
VALUES (7910001, 7600001, 7900001, 'SUSPENSION_REQUESTED', 'ADMIN', 1000004, 'Requested suspension', NULL, 'PENDING');
""")
    rejected("suspension action log requires suspension request id", """
INSERT INTO punishment_action_logs (id, punishment_id, action_type, actor_type, actor_id, reason)
VALUES (7910002, 7600001, 'SUSPENSION_APPROVED', 'ADMIN', 1000005, 'Missing suspension link');
""", 3819)
    ok("suspension approval action log", """
INSERT INTO punishment_action_logs (id, punishment_id, suspension_request_id, action_type, actor_type, actor_id, reason, previous_status, new_status)
VALUES (7910003, 7600001, 7900001, 'SUSPENSION_APPROVED', 'ADMIN', 1000005, 'Approved suspension', 'PENDING', 'APPROVED');
""")
    ok("correct punishment and suspension association accepted", """
INSERT INTO punishment_action_logs (id, punishment_id, suspension_request_id, action_type, actor_type, actor_id, reason, previous_status, new_status)
VALUES (7910004, 7600001, 7900001, 'SUSPENSION_STARTED', 'ADMIN', 1000005, 'Started suspension', 'APPROVED', 'ACTIVE');
""")
    rejected_contains("wrong punishment with suspension request rejected", """
INSERT INTO punishment_action_logs (id, punishment_id, suspension_request_id, action_type, actor_type, actor_id, reason)
VALUES (7910005, 7600004, 7900001, 'SUSPENSION_APPROVED', 'ADMIN', 1000005, 'Cross-punishment link');
""", 1452, "fk_punishment_action_logs_suspension")
    ok("ordinary punishment log with NULL suspension accepted", """
INSERT INTO punishment_action_logs (id, punishment_id, suspension_request_id, action_type, actor_type, actor_id, reason)
VALUES (7910006, 7600004, NULL, 'PAUSED', 'ADMIN', 1000005, 'Ordinary pause');
""")

    # Deadlines and reminders
    ok("cancellation deadline from successful notification", """
INSERT INTO case_deadlines (id, case_type, case_id, deadline_type, status, started_at, deadline_at, start_notification_id)
SELECT 8000001, 'CANCELLATION_REQUEST', 5000001, 'CANCELLATION_CONFIRMATION', 'PENDING',
       n.sent_at, DATE_ADD(n.sent_at, INTERVAL 48 HOUR), n.id
FROM notifications n WHERE n.id=7800001;
""")
    check("cancellation deadline is exactly 48h", scalar("SELECT TIMESTAMPDIFF(HOUR, started_at, deadline_at) FROM case_deadlines WHERE id=8000001;") == "48")
    rejected("duplicate cancellation deadline rejected", """
INSERT INTO case_deadlines (id, case_type, case_id, deadline_type, status, started_at, deadline_at, start_notification_id)
VALUES (8000002, 'CANCELLATION_REQUEST', 5000001, 'CANCELLATION_CONFIRMATION', 'PENDING', UTC_TIMESTAMP(3), DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 48 HOUR), 7800001);
""", 1062)
    rejected("cancellation deadline without notification rejected", """
INSERT INTO case_deadlines (id, case_type, case_id, deadline_type, status, started_at, deadline_at)
VALUES (8000003, 'CANCELLATION_REQUEST', 4000003, 'CANCELLATION_CONFIRMATION', 'PENDING', UTC_TIMESTAMP(3), DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 48 HOUR));
""", 3819)
    rejected("cancellation deadline 47h rejected", """
INSERT INTO case_deadlines (id, case_type, case_id, deadline_type, status, started_at, deadline_at, start_notification_id)
VALUES (8000004, 'CANCELLATION_REQUEST', 4000003, 'CANCELLATION_CONFIRMATION', 'PENDING', UTC_TIMESTAMP(3), DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 47 HOUR), 7800001);
""", 3819)
    rejected("failed notification cannot start case deadline", """
INSERT INTO case_deadlines (id, case_type, case_id, deadline_type, status, started_at, deadline_at, start_notification_id)
VALUES (8000005, 'CANCELLATION_REQUEST', 4000003, 'CANCELLATION_CONFIRMATION', 'PENDING', UTC_TIMESTAMP(3), DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 48 HOUR), 7800002);
""", 1452)
    ok("24h reminder task created", """
INSERT INTO scheduled_tasks (id, task_type, business_type, business_id, status, scheduled_at, idempotency_key)
VALUES (8100001, 'CANCELLATION_REMINDER_24H', 'CANCELLATION_REQUEST', 5000001, 'PENDING', UTC_TIMESTAMP(3), 'cancel:5000001:reminder:24h');
""")
    rejected("24h reminder idempotency key duplicate rejected", """
INSERT INTO scheduled_tasks (id, task_type, business_type, business_id, status, scheduled_at, idempotency_key)
VALUES (8100002, 'CANCELLATION_REMINDER_24H', 'CANCELLATION_REQUEST', 5000001, 'PENDING', UTC_TIMESTAMP(3), 'cancel:5000001:reminder:24h');
""", 1062)
    ok("40h reminder task created", """
INSERT INTO scheduled_tasks (id, task_type, business_type, business_id, status, scheduled_at, idempotency_key)
VALUES (8100003, 'CANCELLATION_REMINDER_40H', 'CANCELLATION_REQUEST', 5000001, 'PENDING', UTC_TIMESTAMP(3), 'cancel:5000001:reminder:40h');
""")

    # V7 idempotency
    run_file(ROOT / "database" / "migration" / "V7__initialize_base_data.sql")
    check("V7 rerun keeps 3 roles", scalar("SELECT COUNT(*) FROM roles;") == "3")
    check("V7 rerun keeps 18 categories", scalar("SELECT COUNT(*) FROM categories;") == "18")

    # True concurrent DB insert: same appeal, DIFFERENT rounds. The only possible
    # conflict is open_appeal_id; the round unique key cannot be the cause.
    round_a, round_b = 51, 52
    sql_a = f"""
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7599001, 7400001, 7100003, {round_a}, 1000001, 'Concurrent A', 'Concurrent evidence A', 'PENDING');
"""
    sql_b = f"""
INSERT INTO reexaminations (id, appeal_id, original_decision_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7599002, 7400001, 7100003, {round_b}, 1000001, 'Concurrent B', 'Concurrent evidence B', 'PENDING');
"""
    code_a, code_b, err_a, err_b = run_concurrent_pair(sql_a, sql_b)
    codes = [code_a, code_b]
    failed_err = err_a if code_a != 0 else err_b
    failed_index = "uk_reexaminations_open" if "uk_reexaminations_open" in failed_err else "UNKNOWN"
    round_index_present = "uk_reexaminations_round" in failed_err
    active_count = int(scalar(
        "SELECT COUNT(*) FROM reexaminations "
        "WHERE appeal_id=7400001 AND status IN ('PENDING','IN_PROGRESS');"
    ))
    log(f"CONCURRENT ordinary reexamination: rounds={round_a},{round_b}; "
        f"return_codes={codes}; failed_index={failed_index}; active_count={active_count}")
    check("concurrent ordinary reexamination uses open unique, not round unique",
          sorted(codes) == [0, 1]
          and failed_index == "uk_reexaminations_open"
          and not round_index_present
          and active_count == 1,
          f"codes={codes}, failed_index={failed_index}, round_index={round_index_present}, active={active_count}")
    if sorted(codes) != [0, 1] or failed_index != "uk_reexaminations_open" or active_count != 1:
        log(f"      stderr A: {err_a.strip().replace(chr(10), ' | ')[:500]}")
        log(f"      stderr B: {err_b.strip().replace(chr(10), ' | ')[:500]}")

    # Same concurrency test for account association reexamination.
    round_a, round_b = 51, 52
    sql_a = f"""
INSERT INTO account_association_reexaminations
(id, appeal_id, association_case_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7599101, 7450001, 7300001, {round_a}, 1000002, 'Concurrent account A', 'Account evidence A', 'PENDING');
"""
    sql_b = f"""
INSERT INTO account_association_reexaminations
(id, appeal_id, association_case_id, reexamination_round, applicant_id, application_reason, new_evidence_summary, status)
VALUES (7599102, 7450001, 7300001, {round_b}, 1000002, 'Concurrent account B', 'Account evidence B', 'PENDING');
"""
    code_a, code_b, err_a, err_b = run_concurrent_pair(sql_a, sql_b)
    codes = [code_a, code_b]
    failed_err = err_a if code_a != 0 else err_b
    failed_index = "uk_account_association_reexam_open" if "uk_account_association_reexam_open" in failed_err else "UNKNOWN"
    round_index_present = "uk_account_association_reexam_round" in failed_err
    active_count = int(scalar(
        "SELECT COUNT(*) FROM account_association_reexaminations "
        "WHERE appeal_id=7450001 AND status IN ('PENDING','IN_PROGRESS');"
    ))
    log(f"CONCURRENT account reexamination: rounds={round_a},{round_b}; "
        f"return_codes={codes}; failed_index={failed_index}; active_count={active_count}")
    check("concurrent account reexamination uses open unique, not round unique",
          sorted(codes) == [0, 1]
          and failed_index == "uk_account_association_reexam_open"
          and not round_index_present
          and active_count == 1,
          f"codes={codes}, failed_index={failed_index}, round_index={round_index_present}, active={active_count}")
    if sorted(codes) != [0, 1] or failed_index != "uk_account_association_reexam_open" or active_count != 1:
        log(f"      stderr A: {err_a.strip().replace(chr(10), ' | ')[:500]}")
        log(f"      stderr B: {err_b.strip().replace(chr(10), ' | ')[:500]}")

    log("")
    log(f"SUMMARY pass={pass_count} fail={fail_count}")
    log("")
    log("NOT EXECUTED - BACKEND BUSINESS RULES")
    for item in backend_pending:
        log(f"PENDING  {item}")
    log("")
    log("NOT EXECUTED - TRUE BACKEND CONCURRENCY")
    for item in concurrency_pending:
        log(f"PENDING  {item}")
    log("")
    log("DB-EXECUTED CONCURRENCY")
    log("The PASS record above is a database-level concurrency test; backend transaction concurrency remains pending.")

    LOG.parent.mkdir(parents=True, exist_ok=True)
    LOG.write_text("\n".join(records) + "\n", encoding="utf-8")
    return 0 if fail_count == 0 else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:
        print(f"FATAL: {exc}", file=sys.stderr)
        sys.exit(2)