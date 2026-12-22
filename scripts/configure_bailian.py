"""Interactive V16 only. Never accept keys as command line parameters."""
from getpass import getpass
from pathlib import Path
import os, re, sys
from prepare_secrets import secret_folder

def main():
    root = Path(__file__).resolve().parents[1]
    os.environ.update(COMPOSE_PROJECT_NAME="neighbortrade-v16", NT_SECRET_PREFIX="v16/")
    folder = secret_folder(root) / "assistant"
    path = folder / "assistant.properties"
    if folder.is_symlink() or folder.resolve() != folder or path.is_symlink():
        raise SystemExit("配置目录不可重定向")
    if path.exists():
        raise SystemExit("已存在本机配置，未覆盖。修改前请备份原文件。")
    if not sys.stdin.isatty():
        raise SystemExit("请在本地交互式终端中运行")
    print("仅适用于北京地域百炼按量推理 API Key，模型 qwen3-vl-plus。调用可能产生费用。")
    print("该配置同时启用原问答。发布助手限每个后端进程 10 次尝试，问答独立限流。")
    if input("确认使用上述配置请输入 YES，其他输入退出：").strip() != "YES":
        return
    base = input("复制北京业务空间左侧 OpenAI 兼容 Base URL，粘贴后按回车：").strip().rstrip("/")
    if not re.fullmatch(r"https://(?:ws-[a-z0-9-]{3,60}\.cn-beijing\.maas\.aliyuncs\.com|dashscope\.aliyuncs\.com)/compatible-mode/v1", base):
        raise SystemExit("地址不符合北京百炼兼容接口，请复制左侧以 /compatible-mode/v1 结尾的完整地址。")
    key = getpass("粘贴 API Key 后按回车（不会显示）：").strip()
    if not re.fullmatch(r"sk-[a-zA-Z0-9_.-]{12,400}", key):
        raise SystemExit("格式不符合预期，未写入。请核对地域与密钥类型。")
    folder.mkdir(parents=True, exist_ok=True)
    with path.open("x", encoding="ascii") as file:
        file.write(f"neighbortrade.assistant.base-url={base}\n"
                   "neighbortrade.assistant.model=qwen3-vl-plus\n"
                   "neighbortrade.listing.calls=10\n"
                   "neighbortrade.listing.vision=true\n"
                   "neighbortrade.assistant.api-key=" + key + "\n")
    print("已写入 V16 本机配置。后端重启后生效。请勿上传此文件。")

if __name__ == "__main__":
    main()
