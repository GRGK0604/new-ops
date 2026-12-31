# NEW-OPS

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

- **概览**：可选 1 天、7 天、30 天、90 天或自定义时段，查看消耗、请求数、Tokens 和平均 RPM/TPM，另有趋势图和各模型的消耗占比
- **日志**：搜索时自动判断关键词是模型、令牌、渠道还是 Request ID，可按类型和时间筛选；详情页显示模型单价、首字时间、是否流式和请求 ID
- **渠道**：按分组和状态筛选，单个或批量测速，启用、禁用、批量改分组；编辑渠道时可以从上游拉取模型列表，勾选需要的加入
- **令牌与管理**：管理令牌，支持批量复制；管理员还可以管理用户、兑换码、分组、模型定价和系统设置；另有签到、两步验证和登录设备管理
- **多站点**：可以添加多个 New-API 站点并随时切换，支持浅色和深色主题

## 安装

### 下载 APK

在 [Releases](https://github.com/GRGK0604/new-ops/releases) 页面下载最新的 APK 安装即可，要求 Android 8.0 或更高版本

### 从源码构建

需要 JDK 17 和 Android SDK（平台 android-37.1，Build Tools 36.0.0）

```bash
git clone https://github.com/GRGK0604/new-ops.git
cd new-ops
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

### GitHub Actions 手动编译发布

工作流：[手动编译发布（arm64）](.github/workflows/release.yml)。仅手动触发，生成签名的 `arm64-v8a` release APK 和 SHA-256 校验文件，并发布到 GitHub Releases。

先在仓库 **Settings → Secrets and variables → Actions** 中添加以下 Secrets：

| Secret | 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 发布签名 keystore 文件的 Base64 内容 |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | 签名密钥别名 |
| `ANDROID_KEY_PASSWORD` | 签名密钥密码 |

已有发布签名时请沿用原 keystore，后续更新需保持同一签名。首次发布可用 JDK 的 `keytool` 创建：

```bash
keytool -genkeypair -keystore release.keystore -alias new-ops -keyalg RSA -keysize 2048 -validity 10000
```

将 keystore 转为 Base64，复制输出到 `ANDROID_KEYSTORE_BASE64`：

```bash
python -c "import base64,pathlib; print(base64.b64encode(pathlib.Path('release.keystore').read_bytes()).decode())"
```

将工作流提交到默认分支后，进入 **Actions → 手动编译发布（arm64）→ Run workflow**，选择构建分支并填写新版本号，例如 `0.1.0` 或 `0.2.0-beta.1`；可勾选预发布。

工作流会先运行 Lint，再构建 APK、验证签名和原生库 ABI。APK 命名为 `new-ops-<版本号>-arm64-v8a.apk`，同时上传 Actions 构建产物和 `v<版本号>` Release；已有标签会拒绝覆盖。`versionCode` 使用该工作流的运行序号递增。未配置签名 Secrets 时直接报错，不会发布临时调试签名的安装包。

## 使用方式

- 打开 App 后填入站点地址，例如 `https://api.example.com`，再用 New-API 的账号和密码登录；账号开启了两步验证的，会提示输入验证码
- 所有站点（含局域网和本机）只允许 HTTPS。已有 HTTP 站点需先在服务端配置 HTTPS，再在连接页修改地址并重新登录。客户端不会通过 HTTP 探测站点或沿用旧凭证。
- 需要 New-API v1.0.0-rc.22 或更新版本
- 用管理员账号登录时，会多出渠道、用户、兑换码、分组、模型定价和系统设置这几个入口；普通用户只看得到自己的用量、日志和令牌
- 想再加一个站点，在「我的」里添加；切换站点也在这里

## 目录结构

```
app/java/com/new-api/ops/
├── data/        网络请求、站点与登录状态的存储、偏好设置
├── ui/          各页面和共用组件，按功能分目录
│   ├── home/    概览
│   ├── logs/    日志
│   ├── channels/渠道
│   ├── tokens/  令牌
│   ├── admin/   用户、兑换码、分组、模型定价、系统设置
│   └── me/      我的、账号安全、站点切换
└── util/        格式化与换算
docs/            架构说明、接口约定和截图
```

## 许可证

[AGPL-3.0](LICENSE)
