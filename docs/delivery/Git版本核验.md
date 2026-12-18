# NeighborTrade 版本管理与核验

## V11-C 版本范围

开发分支 feature/v11c-user-community-credit，基线 v11.2.0 对应 956bbc1a087ce5d5d42797bb7088317a68af663e。用 git merge-base --is-ancestor v11.2.0 HEAD 验证继承，git log --reverse --oneline v11.2.0..HEAD 查看本轮记录。最终哈希及远端结果见本机 09-V11-C 的 03-Git与变更清单.md。不据迁移时间或源码时间推定提交周期。

本项目于 2026-12-13 把已有 V10 工程首次纳入 Git。主分支为 `main`，带说明的标签 `v10-import` 标记导入基线。V1–V10 是数据库迁移序号，不能用来计算 Git 提交次数。12 月 19 日截止前，由本次导入开始的记录不足课程要求的六周。

## 在仓库根目录核对

```powershell
git status --short --branch
git log --reverse --format="%h %aI %cI %an %s" HEAD
git rev-list --count HEAD
git diff --stat v10-import HEAD
git fsck --full
```

日志依次列出短哈希、作者时间、提交时间、作者和摘要。用 `git show <哈希>` 查看实际改动。次数统计包含首次导入和合并，提交意义需人工审阅。浅克隆需先取得完整历史。分发的离线包只包含 main 和导入标签，在新目录执行 `git clone -b main NeighborTrade-V10.bundle review` 后核对。

## 日常提交

1. 每个独立变更使用简短主题分支，完成测试后合入 main。按改动意图使用 feat、fix、test、docs、ci 等前缀，说明动机及验证结果。
2. 用 `git add -- <具体文件>` 选择文件，查看 `git diff --cached`，执行 `python scripts/check_repository.py`。脚本读取 Git 索引中的文件名和内容，不输出密钥值。路径与令牌规则无法识别所有敏感内容，仍需人工核对。GitHub 工作流在推送后也会检查。
3. 提交前确认项目身份与目标私有仓库属于本人。提交署名和推送鉴权分别管理。公开展示时隐藏登录、密钥和账号密码。离线仓库含姓名和学号，仅提供给授权评审人员。
4. 更新离线包时，在原开发仓库运行 `git bundle create 新文件名.bundle main v10-import`，再用 `git bundle verify 新文件名.bundle` 和全新克隆核验。旧包只记录导出当时的历史。

## 复核已有交付版本

基线与原 V10 ZIP 的 03-源码 目录有 514 个同名文件，其中 511 个字节一致。三个 Dockerfile 受 .gitattributes 约束，统一为 LF 后相同。Git 另含一份此前交付版本的核验 JSON。源码基线之后的调整可用上面的 diff 命令查看。原 ZIP 与 Git 导出分别保存，保留各自的生成背景。
