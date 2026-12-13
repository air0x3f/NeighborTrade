"""生产预检的纯数据单元测试，不需要 Docker 守护进程或真实服务器。"""
import unittest
from pathlib import Path

from production_preflight import (analyze_env_text, inspect_config, inspect_env,
                                  memory_findings, parse_size, published_ports)


def levels(findings):
    return {level for level, _ in findings}


def messages(findings, level="FAIL"):
    return " | ".join(message for current, message in findings if current == level)


def safe_config():
    return {
        "services": {
            "db": {"ports": None},
            "migrate": {},
            "backend": {"ports": None},
            "frontend": {"ports": [{"mode": "ingress", "host_ip": "127.0.0.1",
                                    "target": 8080, "published": "18000", "protocol": "tcp"}],
                         "networks": {"web": None}},
            "edge": {
                "networks": {"web": None},
                "ports": [{"mode": "ingress", "target": 80, "published": "80", "protocol": "tcp"},
                          {"mode": "ingress", "target": 443, "published": "443", "protocol": "tcp"}],
                "depends_on": {"frontend": {"condition": "service_healthy", "required": True}},
            },
        }
    }


class PortParsingTests(unittest.TestCase):
    def test_integer_and_string_ports_are_both_compared_as_text(self):
        self.assertEqual(published_ports({"ports": [{"published": 18000, "host_ip": "127.0.0.1"}]}),
                         [("18000", "127.0.0.1", "tcp")])
        self.assertEqual(published_ports({}), [])


class ConfigurationTests(unittest.TestCase):
    def test_production_shaped_configuration_has_no_failures(self):
        findings = inspect_config(safe_config())
        self.assertNotIn("FAIL", levels(findings))
        self.assertIn("edge 只发布 80/443", messages(findings, "OK"))

    def test_database_port_published_to_host_is_rejected(self):
        config = safe_config()
        config["services"]["db"]["ports"] = [{"host_ip": "0.0.0.0", "published": "3306", "target": 3306}]
        self.assertIn("db 端口不应发布到主机", messages(inspect_config(config), "FAIL"))

    def test_public_frontend_binding_is_rejected(self):
        config = safe_config()
        config["services"]["frontend"]["ports"][0]["host_ip"] = "0.0.0.0"
        self.assertIn("必须绑定 127.0.0.1", messages(inspect_config(config), "FAIL"))

    def test_host_network_and_privileged_containers_are_rejected(self):
        config = safe_config()
        config["services"]["backend"]["network_mode"] = "host"
        config["services"]["migrate"]["privileged"] = True
        text = messages(inspect_config(config), "FAIL")
        self.assertIn("host 网络", text)
        self.assertIn("privileged", text)

    def test_missing_or_usurping_edge_is_rejected(self):
        config = safe_config()
        del config["services"]["edge"]
        self.assertIn("缺少 edge", messages(inspect_config(config), "FAIL"))
        config = safe_config()
        config["services"]["edge"]["ports"][1]["published"] = "8443"
        self.assertIn("缺少公网端口", messages(inspect_config(config), "FAIL"))
        config = safe_config()
        config["services"]["edge"]["ports"].append({"published": "8080", "protocol": "tcp"})
        self.assertIn("不应发布非 80/443", messages(inspect_config(config), "FAIL"))

    def test_edge_without_health_dependency_only_warns(self):
        config = safe_config()
        config["services"]["edge"]["depends_on"] = {}
        findings = inspect_config(config)
        self.assertNotIn("FAIL", levels(findings))
        self.assertIn("瞬时 502", messages(findings, "WARN"))

    def test_edge_on_another_network_is_rejected(self):
        # 本机预演真实踩到：edge 在默认网络、frontend 在 web 网络，所有请求 502。
        config = safe_config()
        del config["services"]["edge"]["networks"]
        self.assertIn("不在同一网络", messages(inspect_config(config), "FAIL"))

    def test_missing_networks_means_both_on_default_network(self):
        config = safe_config()
        for name in ("frontend", "edge"):
            del config["services"][name]["networks"]
        self.assertNotIn("不在同一网络", messages(inspect_config(config), "FAIL"))


class EnvFileTests(unittest.TestCase):
    def test_clean_file_is_accepted(self):
        findings = analyze_env_text("SITE_ADDRESS=trade.example.com\nACME_EMAIL=owner@example.com\n")
        self.assertEqual(levels(findings), {"OK"})

    def test_bom_is_rejected_with_fix_hint(self):
        findings = analyze_env_text("\ufeffSITE_ADDRESS=trade.example.com\n")
        self.assertIn("BOM", messages(findings))

    def test_crlf_is_rejected_with_fix_hint(self):
        findings = analyze_env_text("SITE_ADDRESS=trade.example.com\r\nACME_EMAIL=owner@example.com\r\n")
        self.assertIn("CRLF", messages(findings))

    def test_spaces_around_equals_only_warn(self):
        findings = analyze_env_text("SITE_ADDRESS = trade.example.com\n")
        self.assertIn("等号两侧有空格", messages(findings, "WARN"))
        self.assertNotIn("FAIL", levels(findings))

    def test_lines_without_equals_warn(self):
        self.assertIn("没有等号", messages(analyze_env_text("SITE_ADDRESS=trade.example.com\noops\n"), "WARN"))


class EnvironmentTests(unittest.TestCase):
    def test_domain_and_email_are_accepted(self):
        findings = inspect_env({"SITE_ADDRESS": "trade.example.com", "ACME_EMAIL": "owner@example.com"})
        self.assertNotIn("FAIL", levels(findings))

    def test_url_scheme_and_path_are_rejected(self):
        for value in ["https://trade.example.com", "trade.example.com/app"]:
            self.assertIn("只写域名", messages(inspect_env(
                {"SITE_ADDRESS": value, "ACME_EMAIL": "owner@example.com"}), "FAIL"))

    def test_ip_only_deployment_warns_about_certificate(self):
        findings = inspect_env({"SITE_ADDRESS": "203.0.113.7", "ACME_EMAIL": "owner@example.com"})
        self.assertIn("自签证书", messages(findings, "WARN"))
        self.assertNotIn("FAIL", levels(findings))

    def test_missing_or_invalid_email_is_rejected(self):
        for value in ["", "owner.example.com"]:
            self.assertIn("ACME_EMAIL", messages(inspect_env(
                {"SITE_ADDRESS": "trade.example.com", "ACME_EMAIL": value}), "FAIL"))
        self.assertIn("SITE_ADDRESS", messages(inspect_env({"ACME_EMAIL": "owner@example.com"}), "FAIL"))


class MemoryTests(unittest.TestCase):
    @staticmethod
    def limits(db, backend, frontend, edge):
        return {"services": {"db": {"mem_limit": db}, "backend": {"mem_limit": backend},
                             "frontend": {"mem_limit": frontend}, "edge": {"mem_limit": edge}}}

    def test_memory_units_are_parsed(self):
        self.assertEqual(parse_size("768m"), 768 * 1024 ** 2)
        self.assertEqual(parse_size("1g"), 1024 ** 3)
        self.assertEqual(parse_size(1048576), 1048576)
        self.assertEqual(parse_size("not-a-size"), 0)

    def test_default_limits_cannot_fit_a_two_gigabyte_server(self):
        config = self.limits("1g", "768m", "128m", "192m")
        self.assertIn("必定 OOM", messages(memory_findings(config, 2 * 1024 ** 3), "FAIL"))

    def test_small_profile_fits_a_two_gigabyte_server(self):
        config = self.limits("672m", "640m", "64m", "96m")
        # 迁移容器是一次性任务，只在启动瞬间与数据库重叠，不计入常驻合计。
        config["services"]["migrate"] = {"mem_limit": "512m", "restart": "no"}
        self.assertNotIn("FAIL", levels(memory_findings(config, 2 * 1024 ** 3)))

    def test_four_gigabyte_server_is_comfortable(self):
        config = self.limits("1g", "768m", "128m", "192m")
        self.assertNotIn("FAIL", levels(memory_findings(config, 4 * 1024 ** 3)))
        self.assertNotIn("WARN", levels(memory_findings(config, 4 * 1024 ** 3)))


if __name__ == "__main__":
    unittest.main()