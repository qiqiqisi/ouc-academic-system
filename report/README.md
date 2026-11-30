# OUC 教务管理系统实验报告

[查看 PDF](ouc-academic-system-report.pdf) · [LaTeX 主文件](main.tex) · [模板二原版](https://github.com/qiqiqisi/Latex_Used/tree/21a7629a9dadceca62825c52833e8d3ab842cdbf/table-report)

报告沿用模板二的基本信息表和三栏结构。正文中的关系图和选课流程图由 TikZ 绘制。

## 编译

从仓库根目录进入 `report`，使用 XeLaTeX 编译两遍。

```powershell
Set-Location report
xelatex -interaction=nonstopmode -halt-on-error -jobname=ouc-academic-system-report main.tex
xelatex -interaction=nonstopmode -halt-on-error -jobname=ouc-academic-system-report main.tex
```

## 截图

原 `asset` 目录中，11 月 25 日的 58 张截图展示当前学期开课版。11 月 24 日的 19 张 Snipaste 截图和另 17 张中文命名截图来自较早的界面或启动过程。报告使用下面 12 张新版截图的裁切版。裁切时去掉顶栏账号，并遮住选课和资料审核中的师生标识。

| 截图 | 11 月 25 日原图时间 |
| --- | --- |
| [登录](figures/login.png) | 11:07:46 |
| [一次性验证码](figures/totp.png) | 11:08:24 |
| [管理者总览](figures/admin-dashboard.png) | 11:08:56 |
| [课程目录](figures/course-catalog.png) | 11:11:48 |
| [学期开课](figures/admin-offering.png) | 11:13:52 |
| [发布通告](figures/admin-notice.png) | 11:15:52 |
| [评奖项目](figures/admin-award.png) | 11:16:50 |
| [学生选课申请](figures/student-enrollment.png) | 11:17:42 |
| [教师审核选课](figures/teacher-review.png) | 11:27:32 |
| [资料审核结果](figures/admin-profile-review.png) | 11:34:14 |
| [课程成绩与排名](figures/student-grades.png) | 11:49:26 |
| [学生课表](figures/student-timetable.png) | 11:52:44 |
