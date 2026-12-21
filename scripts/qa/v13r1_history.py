"""Seed only the isolated R1 demo, never rewrite an existing fixture."""
import json
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
CONTAINER = "neighbortrade-v13r1-db-1"


def main():
    if sys.argv[1:] != ["--seed-r1-demo"]:
        raise SystemExit("Use --seed-r1-demo for the local V13-R1 demo only")
    labels = json.loads(subprocess.check_output([
        "docker", "inspect", "--format", "{{json .Config.Labels}}", CONTAINER
    ], encoding="utf-8"))
    if (labels.get("com.docker.compose.project") != "neighbortrade-v13r1"
            or labels.get("com.docker.compose.service") != "db"
            or Path(labels["com.docker.compose.project.working_dir"]).resolve() != ROOT
            or not (ROOT / ".secrets/v13r1/demo-products.json").exists()):
        raise SystemExit("Not the R1 demo in this checkout")

    def execute(sql):
        return subprocess.check_output([
            "docker", "exec", "-i", CONTAINER, "sh", "-c",
            'MYSQL_PWD="$(cat /run/secrets/app_password)" exec mysql -uneighbortrade_app '
            '--default-character-set=utf8mb4 -BN neighbortrade_dev'
        ], input=sql, encoding="utf-8").strip()

    if execute("SELECT COUNT(*) FROM products WHERE id IN (81101,81102)") != "0":
        raise SystemExit("Existing data preserved. Run the browser check only.")
    execute(FIXTURE)


FIXTURE = """
SET @s=(select id from users where username='demo_nt_seller'), @b=(select id from users where username='demo_nt_buyer'), @s2=(select id from users where username='demo_nt_seller2');
START TRANSACTION;
INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,province_code,city_code,district_code,location_text,audit_status,listing_status,published_at,trade_version)
VALUES (81101,@s,1105,'演示 · 长历史文具','分页验收',237,'GOOD','310000','310100','310101','上海','APPROVED','LISTED',UTC_TIMESTAMP(),237),
(81102,@s2,1105,'演示 · 第二响应','分页验收',22,'GOOD','310000','310100','310101','上海','APPROVED','LISTED',UTC_TIMESTAMP(),1);
INSERT INTO listing_prices WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<237)
SELECT 81101,n,n,DATE_ADD('2026-10-01',INTERVAL n DIV 4 SECOND) FROM seq;
INSERT INTO demands(id,owner_id,kind,state,revision,title,category_id,details,delivery,budget_max,quantity,expires,published)
VALUES(81201,@b,'BUY','PUBLISHED',237,'演示 · 分页验收文具',1105,'隔离验收历史','ANY',500,1,UTC_TIMESTAMP()+INTERVAL 30 DAY,UTC_TIMESTAMP());
INSERT INTO demand_replies(id,demand_id,revision,responder,product_id,product_version,note,state,created)
SELECT 82000+revision,81201,revision,IF(revision%2,@s,@s2),IF(revision%2,81101,81102),IF(revision%2,revision,1),CONCAT('演示响应',revision),'WITHDRAWN',published FROM listing_prices WHERE product_id=81101;
COMMIT;
"""

if __name__ == "__main__":
    main()
