简体中文 | [English](README.en.md)

# New-API Ops

[New-API](https://github.com/QuantumNous/new-api) 的安卓客户端，可以在手机上查看用量和日志，管理渠道、令牌与站点设置

**适用对象**：自建 New-API 的站长和管理员，也适合想在手机上查看自己用量和令牌的普通用户

## 界面预览

<table>
  <tr>
    <td width="25%"><img src="docs/images/01-home.png" alt="概览"></td>
    <td width="25%"><img src="docs/images/02-logs.png" alt="日志"></td>
    <td width="25%"><img src="docs/images/03-log-detail.png" alt="日志详情"></td>
    <td width="25%"><img src="docs/images/04-channels.png" alt="渠道"></td>
  </tr>
</table>

## 功能

- **概览**：可选 1 小时、1 天、7 天、30 天或自定义时段，查看消耗、请求数、Tokens 和成功率，以及实时 RPM/TPM，另有趋势图和各模型的消耗占比
- **日志**：搜索时自动判断关键词是模型、令牌、渠道还是 Request ID，可按类型和时间筛选；详情页显示模型单价、首字时间、是否流式和请求 ID
- **渠道**：按分组和状态筛选，单个或批量测速，启用、禁用、批量改分组；编辑渠道时可以从上游拉取模型列表，勾选需要的加入
- **令牌与管理**：管理令牌，支持批量复制；管理员还可以管理用户、兑换码、分组、模型定价和系统设置；另有签到、两步验证和登录设备管理
- **多站点**：可以添加多个 New-API 站点并随时切换，支持浅色和深色主题

## 安装

### 下载 APK

在 [Releases](https://github.com/dahetaoa/newapi-ops/releases) 页面下载最新的 APK 安装即可，要求 Android 8.0 或更高版本

### 从源码构建

需要 JDK 17 和 Android SDK（compileSdk 36）

```bash
git clone https://github.com/dahetaoa/newapi-ops.git
cd newapi-ops
./gradlew assembleDebug
```

构建好的安装包在 `app/build/outputs/apk/debug/`

要构建签名的 release 包，在项目根目录新建 `keystore.properties`，然后运行 `./gradlew assembleRelease`

```properties
storeFile=release.keystore
storePassword=你的密码
keyAlias=你的别名
keyPassword=你的密码
```

## 使用方式

- 打开 App 后填入站点地址，例如 `https://api.example.com`，再用 New-API 的账号和密码登录；账号开启了两步验证的，会提示输入验证码
- 需要 New-API v1.0.0-rc.52 或更新版本
- 用管理员账号登录时，会多出渠道、用户、兑换码、分组、模型定价和系统设置这几个入口；普通用户只看得到自己的用量、日志和令牌
- 想再加一个站点，在「我的」里添加；切换站点也在这里

## 目录结构

```
app/src/main/java/com/newapi/ops/
├── data/        网络请求、站点与登录状态的存储、偏好设置
├── ui/          各页面和共用组件，按功能分目录
│   ├── home/    概览
│   ├── logs/    日志
│   ├── channels/渠道
│   ├── tokens/  令牌
│   ├── admin/   用户、兑换码、分组、模型定价、系统设置
│   └── me/      我的、账号安全、站点切换
└── util/        格式化与换算
app/src/test/    单元测试
docs/            架构说明、接口约定和截图
design-demos/    界面原型
```

## 许可证

[AGPL-3.0](LICENSE)
