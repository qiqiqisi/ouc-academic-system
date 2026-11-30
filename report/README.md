# OUC 教务管理系统实验报告

[查看 PDF](ouc-academic-system-report.pdf) · [LaTeX 主文件](main.tex) · [模板二原版](https://github.com/qiqiqisi/Latex_Used/tree/21a7629a9dadceca62825c52833e8d3ab842cdbf/table-report)

报告沿用模板二的基本信息表和三栏结构。班级、课程、学期、任课教师及实验课时间取自[模板示例](https://github.com/qiqiqisi/Latex_Used/blob/21a7629a9dadceca62825c52833e8d3ab842cdbf/table-report/%E6%A8%A1%E6%9D%BF%E5%AE%9E%E4%BE%8B.png)。正文中的关系图和选课流程图由 TikZ 绘制。

## 编译

从仓库根目录进入 `report`，使用 XeLaTeX 编译两遍。

```powershell
Set-Location report
xelatex -interaction=nonstopmode -halt-on-error -jobname=ouc-academic-system-report main.tex
xelatex -interaction=nonstopmode -halt-on-error -jobname=ouc-academic-system-report main.tex
```

## 截图

附录收录原 `asset` 目录中 2026 年 11 月 25 日的 58 张新版截图，每张都保留原始画幅和 2549 × 1403 像素尺寸。公开版只遮住登录账号、师生标识和上传文件名。11 月 24 日的 19 张 Snipaste 截图和另外 17 张中文命名截图来自早期界面或启动过程。

正文里的截图编号可直接跳转到相应画面。附录编排及每张图的标题见 [screenshots.tex](screenshots.tex)。

| 附录部分 | 截图编号 |
| --- | --- |
| 登录与验证 | 1–2 |
| 管理者工作台 | 3–33 |
| 教师工作台 | 34–41 |
| 学生工作台 | 42–58 |
