# OUC 教务管理系统前端

从仓库根目录运行 `scripts/run-local.ps1`，启动数据库、后端和本工作台。首次初始化及完整步骤见 [项目 README](../README.md)。

后端已启动时，可在本目录单独运行：

```powershell
npm.cmd ci
npm.cmd run dev -- --host localhost
```

开发服务默认将 `/api` 代理到 `127.0.0.1:8080`。静态检查使用 `npm.cmd run build` 与 `npm.cmd run lint`。
