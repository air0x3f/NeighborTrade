# NeighborTrade 工作目录约定

- 所有后续项目工作均在 `D:\DeepSeek Harness\dsh-work\NeighborTrade` 下进行。
- 交付文件统一存放在项目根的 `交付资料`，先阅读 `交付资料/00-文件导航.md`。不再向原C盘聊天目录的outputs写入项目交付物。
- 正在开发的源码是根目录的backend、frontend等工程；`交付资料/01-完整交付包`里的源码是交付快照，不能作为开发目录修改。
- 临时脚本、构建过程和调试记录放在项目内work；当前材料与历史资料分开，历史截图、报告和旧包不得冒充当前结果。
- 打包及全项目检索时排除交付资料，避免重复源码和递归打包；密钥、.secrets、work、.tools、node_modules、target、dist不得进入提交源码包。
