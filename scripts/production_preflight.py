"""NeighborTrade 公网部署预检。只读检查，不打印任何凭据内容。

在项目根目录运行（需要 Docker CLI，但不需要 Docker 守护进程正在运行）：

    python3 scripts/production_preflight.py

退出码 0 表示可以启动；1 表示存在必须先修正的问题。警告项不阻塞启动。
"""
import argparse
import json
import re
import shutil
import subprocess
from pathlib import Path

from prepare_secrets import prepare

ROOT = Path(__file__).resolve().parents[1]
COMPOSE_FILES = ("docker-compose.yml", "deploy/production/compose.prod.yml")
EMAIL = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")
IPV4 = re.compile(r"^\d{1,3}(?:\.\d{1,3}){3}$")
LOCAL_NAMES = {"localhost", "127.0.0.1", "::1"}
PUBLIC_PORTS = {"edge": {"80", "443"}}
MIN_FREE_BYTES = 8 * 1024 ** 3


def compose_command(docker: str = "docker", extra_files=()) -> list[str]:
    command = [docker, "compose"]
    for name in (*COMPOSE_FILES, *extra_files):
        command += ["-f", name]
    return command + ["config", "--format", "json"]


def resolved_config(root: Path = ROOT, docker: str = "docker", extra_files=()) -> dict:
    try:
        output = subprocess.check_output(
            compose_command(docker, extra_files), cwd=root, text=True, encoding="utf-8",
            stderr=subprocess.PIPE
        )
    except FileNotFoundError as error:
        raise SystemExit("找不到 docker 命令；预检需要 Docker CLI（无需守护进程运行）。") from error
    except subprocess.CalledProcessError as error:
        detail = (error.stderr or "").strip().splitlines()
        raise SystemExit("compose 配置无法解析，请先检查 .env 和生产覆盖文件：\n"
                         + ("\n".join(detail[-6:]) or str(error))) from error
    except OSError as error:
        raise SystemExit("无法执行 docker compose：" + str(error)) from error
    return json.loads(output)


def published_ports(service: dict) -> list[tuple[str, str, str]]:
    """返回 (published, host_ip, protocol)，兼容 YAML 里写成整数或字符串的端口。"""
    result = []
    for entry in service.get("ports") or []:
        result.append((str(entry.get("published", "")), str(entry.get("host_ip", "")),
                       str(entry.get("protocol", "tcp"))))
    return result


def service_networks(service: dict) -> set[str]:
    """解析后的 networks 可能是 {名称: None}；缺省表示落在默认网络。"""
    networks = service.get("networks")
    if not networks:
        return {"default"}
    if isinstance(networks, dict):
        return set(networks)
    return set(networks)


SIZE = re.compile(r"^\s*(\d+(?:\.\d+)?)\s*([kmg]?)b?\s*$", re.I)
UNITS = {"": 1, "k": 1024, "m": 1024 ** 2, "g": 1024 ** 3}


def parse_size(value) -> int:
    """把 672m / 1g / 1048576 解析为字节数；无法解析返回 0。"""
    if isinstance(value, (int, float)):
        return int(value)
    match = SIZE.match(str(value))
    if not match:
        return 0
    return int(float(match.group(1)) * UNITS[match.group(2).lower()])


def memory_findings(config: dict, total_bytes: int) -> list[tuple[str, str]]:
    services = config.get("services") or {}
    # 一次性容器（restart: 'no'，例如 migrate）只在启动瞬间存在，不参与常驻合计。
    resident = {name: service for name, service in services.items()
                if str((service or {}).get("restart", "")) != "no"}
    limits = sum(parse_size((service or {}).get("mem_limit")) for service in resident.values())
    if limits == 0 or total_bytes <= 0:
        return []
    limit_gb = limits / 1024 ** 3
    total_gb = total_bytes / 1024 ** 3
    if limits > total_bytes:
        return [("FAIL", f"常驻服务内存上限合计 {limit_gb:.1f} GB，超过机器内存 {total_gb:.1f} GB，"
                         "启动后必定 OOM；换 4 GB 机器，或改用 --small 与离线镜像")]
    if limits > total_bytes * 0.8:
        return [("WARN", f"常驻服务内存上限合计 {limit_gb:.1f} GB，接近机器内存 {total_gb:.1f} GB；"
                         "建议加 1–2 GB swap，或改用 --small")]
    return [("OK", f"常驻服务内存上限合计 {limit_gb:.1f} GB，机器内存 {total_gb:.1f} GB")]


def inspect_memory(config: dict) -> list[tuple[str, str]]:
    try:
        meminfo = Path("/proc/meminfo").read_text(encoding="ascii")
        total_kb = int(re.search(r"MemTotal:\s+(\d+)\s+kB", meminfo).group(1))
    except (OSError, AttributeError, ValueError):
        # 非 Linux（例如本机预演）没有 /proc，直接跳过；服务器上才会真正生效。
        return []
    return memory_findings(config, total_kb * 1024)


def analyze_env_text(text: str) -> list[tuple[str, str]]:
    """检查 .env 文本格式。Windows 记事本保存的 BOM/CRLF 会让值带上隐形字符。"""
    findings: list[tuple[str, str]] = []
    if text.startswith("\ufeff"):
        findings.append(("FAIL", ".env 以 UTF-8 BOM 开头（Windows 记事本常见），Linux 会把 BOM 当成"
                                 "第一个变量名的一部分；用 VS Code/nano 另存为 UTF-8 无 BOM，"
                                 "或执行 sed -i '1s/^\\xEF\\xBB\\xBF//' .env"))
    if "\r\n" in text:
        findings.append(("FAIL", ".env 使用 Windows 换行（CRLF），每个值末尾都会带 \\r，"
                                 "会导致域名与邮箱校验失败；执行 sed -i 's/\\r$//' .env 修正"))
    if findings:
        return findings
    for number, line in enumerate(text.splitlines(), 1):
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if "=" not in line:
            findings.append(("WARN", f".env 第 {number} 行没有等号，会被忽略"))
            continue
        key, value = line.split("=", 1)
        if key != key.strip() or value != value.strip():
            findings.append(("WARN", f".env 第 {number} 行等号两侧有空格，可能被解析成错误的值"))
    return findings or [("OK", ".env 格式正常（UTF-8 无 BOM、LF 换行）")]


def inspect_env_file(root: Path = ROOT) -> list[tuple[str, str]]:
    path = root / ".env"
    try:
        text = path.read_text(encoding="utf-8")
    except FileNotFoundError:
        return [("FAIL", "缺少 .env；先执行 cp .env.example .env，再填写 SITE_ADDRESS 与 ACME_EMAIL")]
    except (UnicodeDecodeError, OSError) as error:
        return [("FAIL", f"读不了 .env：{error}；请用 VS Code 另存为 UTF-8")]
    return analyze_env_text(text)


def inspect_config(config: dict) -> list[tuple[str, str]]:
    findings: list[tuple[str, str]] = []
    services = config.get("services") or {}

    for name, service in services.items():
        if service.get("network_mode") == "host":
            findings.append(("FAIL", f"{name} 使用了 host 网络，会绕过端口隔离"))
        if service.get("privileged"):
            findings.append(("FAIL", f"{name} 以 privileged 运行，公网服务器不应如此"))
        if service.get("volumes_from"):
            findings.append(("FAIL", f"{name} 继承了其他容器的全部卷"))

    for name in ("db", "backend", "migrate"):
        ports = published_ports(services.get(name) or {})
        if ports:
            findings.append(("FAIL", f"{name} 端口不应发布到主机，当前为 {ports}"))
        else:
            findings.append(("OK", f"{name} 未发布主机端口，只在容器网络内可达"))

    frontend = services.get("frontend") or {}
    frontend_ports = published_ports(frontend)
    if len(frontend_ports) != 1:
        findings.append(("FAIL", f"frontend 应只发布一个调试端口，当前为 {frontend_ports}"))
    elif frontend_ports[0][1] != "127.0.0.1":
        findings.append(("FAIL", f"frontend 调试端口必须绑定 127.0.0.1，当前为 {frontend_ports[0][1] or '0.0.0.0'}"))
    else:
        findings.append(("OK", f"frontend 仅绑定回环端口 {frontend_ports[0][0]}，公网不绕过 Caddy"))

    edge = services.get("edge")
    if edge is None:
        findings.append(("FAIL", "缺少 edge（Caddy）服务，说明没有叠加 deploy/production/compose.prod.yml"))
    else:
        edge_ports = {port for port, _, protocol in published_ports(edge) if protocol == "tcp"}
        missing = PUBLIC_PORTS["edge"] - edge_ports
        extra = edge_ports - PUBLIC_PORTS["edge"]
        if missing:
            findings.append(("FAIL", f"edge 缺少公网端口 {sorted(missing)}"))
        if extra:
            findings.append(("FAIL", f"edge 不应发布非 80/443 端口：{sorted(extra)}"))
        if not missing and not extra:
            findings.append(("OK", "edge 只发布 80/443，作为唯一公网入口"))
        depends = (edge.get("depends_on") or {}).get("frontend") or {}
        if depends.get("condition") != "service_healthy":
            findings.append(("WARN", "edge 未声明等待 frontend 健康，可能出现瞬时 502"))
        # 本机预演时真实踩到过：edge 落在默认网络，解析不到只挂在 web 网络上的 frontend，
        # 所有请求 502，且日志只说 dial tcp: lookup frontend: i/o timeout。
        shared = service_networks(edge) & service_networks(frontend)
        if not shared:
            findings.append(("FAIL", "edge 与 frontend 不在同一网络（edge="
                                    f"{sorted(service_networks(edge))}, frontend="
                                    f"{sorted(service_networks(frontend))}），Caddy 解析不到 frontend"))
        else:
            findings.append(("OK", f"edge 与 frontend 同在 {sorted(shared)} 网络"))

    for name in services:
        if name not in ("frontend", "edge"):
            unauthorized = [port for port, _, _ in published_ports(services[name])]
            if unauthorized:
                findings.append(("FAIL", f"{name} 不应发布主机端口：{unauthorized}"))
    return findings


def inspect_env(env: dict) -> list[tuple[str, str]]:
    findings: list[tuple[str, str]] = []
    site = (env.get("SITE_ADDRESS") or "").strip()
    email = (env.get("ACME_EMAIL") or "").strip()
    if not site:
        findings.append(("FAIL", ".env 中缺少 SITE_ADDRESS（对外访问的域名）"))
    elif "://" in site or "/" in site or " " in site:
        findings.append(("FAIL", "SITE_ADDRESS 只写域名，不带 http:// 或路径"))
    elif site.lower() in LOCAL_NAMES:
        findings.append(("FAIL", "SITE_ADDRESS 不能是本机地址"))
    elif IPV4.fullmatch(site):
        findings.append(("FAIL", "SITE_ADDRESS 是 IP：Caddyfile 会为 www.<域名> 建站点，IP 无法作为站点地址，"
                                 "edge 会启动失败；公网部署必须用域名（没有域名可先用 sslip.io 的 <IP>.sslip.io）"))
    else:
        findings.append(("OK", f"SITE_ADDRESS 使用域名 {site}"))
    if not email:
        findings.append(("FAIL", ".env 中缺少 ACME_EMAIL（证书到期通知邮箱）"))
    elif not EMAIL.match(email):
        findings.append(("FAIL", f"ACME_EMAIL 不是有效邮箱：{email}"))
    else:
        findings.append(("OK", "ACME_EMAIL 格式正确"))
    return findings


def inspect_secrets(root: Path = ROOT) -> list[tuple[str, str]]:
    try:
        prepare(root, check=True)
    except (ValueError, OSError) as error:
        return [("FAIL", "本地密钥不可用：" + str(error) + "（先运行 python3 scripts/prepare_secrets.py）")]
    findings = [("OK", "四个 Compose 密钥存在且格式正确（内容不显示）")]
    if not (root / ".secrets/assistant").is_dir():
        findings.append(("WARN", ".secrets/assistant 不存在；Docker 会以 root 身份自动建目录。"
                                 "建议先执行 mkdir -p .secrets/assistant"))
    return findings


def inspect_git(root: Path = ROOT) -> list[tuple[str, str]]:
    if not (root / ".git").exists() or shutil.which("git") is None:
        return [("WARN", "未检测到 Git 仓库，跳过“密钥是否被跟踪”的检查")]
    try:
        tracked = subprocess.check_output(["git", "ls-files", "--", ".secrets", ".env"],
                                          cwd=root, text=True, encoding="utf-8").split()
    except (OSError, subprocess.CalledProcessError) as error:
        return [("WARN", "无法查询 Git 索引，跳过密钥跟踪检查：" + str(error))]
    if tracked:
        return [("FAIL", "以下私有文件已被 Git 跟踪，启动前必须移出：" + ", ".join(tracked))]
    return [("OK", ".secrets 与 .env 均未被 Git 跟踪")]


def inspect_disk(root: Path = ROOT) -> list[tuple[str, str]]:
    try:
        free = shutil.disk_usage(root).free
    except OSError as error:
        return [("WARN", "无法读取磁盘余量：" + str(error))]
    gigabytes = free / 1024 ** 3
    if free < MIN_FREE_BYTES:
        return [("WARN", f"项目所在分区仅剩 {gigabytes:.1f} GB；镜像、卷和备份建议留 8 GB 以上")]
    return [("OK", f"项目所在分区剩余 {gigabytes:.1f} GB")]


def report(findings: list[tuple[str, str]]) -> int:
    order = {"FAIL": 0, "WARN": 1, "OK": 2}
    for level, message in sorted(findings, key=lambda item: order[item[0]]):
        print(f"[{level}] {message}")
    failures = sum(1 for level, _ in findings if level == "FAIL")
    warnings = sum(1 for level, _ in findings if level == "WARN")
    if failures:
        print(f"\n结论：必须先修正 {failures} 项问题（另有 {warnings} 项警告）。")
    else:
        print(f"\n结论：可以启动（{warnings} 项警告不阻塞）。")
    return int(bool(failures))


def main() -> int:
    parser = argparse.ArgumentParser(description="NeighborTrade 公网部署预检")
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--extra-compose-file", action="append", default=[],
                        help="追加的 Compose 覆盖文件，例如 2 GB 机器的 compose.small.yml")
    arguments = parser.parse_args()
    root = arguments.root.resolve()
    config = resolved_config(root, extra_files=tuple(arguments.extra_compose_file))
    findings = (inspect_config(config)
                + inspect_env_file(root)
                + inspect_env(config.get("services", {}).get("edge", {}).get("environment", {}))
                + inspect_memory(config)
                + inspect_secrets(root) + inspect_git(root) + inspect_disk(root))
    return report(findings)


if __name__ == "__main__":
    raise SystemExit(main())