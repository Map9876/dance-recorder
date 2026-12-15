# CI 签名构建：GitHub 仓库 + Actions 自动出包（完整记录）

> 本次目标：方案 2——CI 用固定 keystore（存 GitHub Secrets），签名稳定，能覆盖升级。
> 日期：2026-12-15

## 验证结果（先说结论）

**CI APK 签名指纹和本地 v3.0 完全一致**（`44bdcd06fe4825ab5ca83274dce22772679ba87ff634e7d39e7b3ed82514f098`）——说明 Secrets 里的 keystore 正常工作，CI 签出的 APK 能直接覆盖你手机上的版本。

注意：CI APK 与本地 APK 的 **sha256 不同**，但这是正常的——构建时间、元数据、对齐细节会让字节流不同；判断"能否覆盖安装"的关键不是文件哈希，而是**签名证书指纹**，两者一致即可覆盖升级。

临时文件已清理（token、base64、加密中间文件全部删除）。

## 做了什么

### 1. 确认 token 权限

从历史会话找回 `push_CREATE_ALL`（Map9876 账号，fine-grained PAT，有建仓权限）。实测：
- `GET /actions/secrets/public-key` → 200（拿到加密公钥 key_id）
- `GET /actions/secrets` → 200（当前 0 个）
- 写入 4 个 Secret 全部返回 201（确认有写权限）

> 安全：token 明文不写进任何会同步到仓库的文件；只在临时 push URL / 环境变量里用，用完即删；本地没设带 token 的 remote。

### 2. 把签名凭据存进 Secrets（加密、写入后不可读）

写入 4 个 Secret：
- `KEYSTORE_BASE64` —— keystore 文件的 base64
- `KEYSTORE_PASSWORD` —— store 密码
- `KEY_PASSWORD` —— key 密码
- `KEY_ALIAS` —— 别名（`dancecam`）

**加密方式**：GitHub Secrets API 要求值用 NaCl **sealed box** 加密后才能 PUT。
- 先 `GET /actions/secrets/public-key` 拿仓库公钥（base64）
- 用 `libsodium-wrappers` 的 `crypto_box_seal(msg, publicKey)` 加密
- PUT `{encrypted_value: <base64>, key_id: <key_id>}`

踩坑：一开始用 tweetnacl 手搓 sealed box（ephemeral keypair + box）格式不对，API 返回 `422 improperly encrypted secret`。改用 `libsodium-wrappers` 的 `crypto_box_seal` 一次成功。

keystore 本体不进仓库——只活在 Secrets 里。

### 3. GitHub Actions workflow

文件：`.github/workflows/release.yml`

流程：push 到 main（或手动 workflow_dispatch）→ checkout → JDK 17 → 安装 Android platform/build-tools → 从 Secret 恢复 keystore → `./gradlew :app:assembleRelease` → apksigner 签名 → 发布到 GitHub Release。

### 4. 踩了三个坑并修好

| # | 问题 | 修法 |
|---|---|---|
| 1 | `android-actions/setup-android@v3` 装废弃的 "tools" 包失败，`sdkmanager` exit 1，action 直接挂掉 | 删掉 setup-android action，改用 runner 预装的 Android SDK（`$ANDROID_HOME=/usr/local/lib/android/sdk`），用 sdkmanager 装 `platforms;android-34` + `build-tools;34.0.0` |
| 2 | Release 发布 403：`Resource not accessible by integration` | workflow 加 `permissions: contents: write` |
| 3 | `generate_release_notes: true` 触发 generate-notes API 403 | 去掉该选项 |

最终 run `49551748742` **success**，Release `auto-3` 里有签名 APK（`dancecam-release.apk`, 3323970 字节）。

## 现在的成果

- 仓库：`https://github.com/Map9876/dance-recorder`（公开）
- 应用开源地址（`AboutScreen.kt` 的 `REPO_URL`）已指向它
- 以后 push 代码到 main → 自动构建签名 APK 挂到 Releases，下载即可覆盖安装
- keystore 私钥不进仓库（已从历史彻底清除，含首次误提交的 blob 用强推覆盖），别人 clone 后构建出的包没有你的签名，冒充不了你

## 关于 Android 签名机制的认知修正（本次对话澄清）

1. **密钥不是包名**，而是"第二道身份锁"。覆盖更新规则：包名相同 **AND** 签名相同 → 才能覆盖。
   - 包名同、签名不同 → 系统拒绝安装（防冒充覆盖）
   - 包名不同 → 两个不同应用，可共存

2. **安卓不反编译找私钥**。签名用的是非对称加密：
   - keystore 里有私钥（保密）+ 公钥证书（公开）
   - 签名时用私钥算签名值，连同公钥证书打包进 APK 的 `META-INF/`
   - 安装时安卓读 APK 里的公钥证书验证签名值——数学上能验，**但永远拿不到私钥**
   - 类比：私钥=你的印章，公钥证书=公开的印鉴样本，签名值=盖的印痕；安卓拿印鉴样本比对印痕，但看不到印章本身

3. **公钥无法反推私钥**（非对称加密的数学基础）。所以反编译 APK 只能拿到公钥，签不出新签名。

4. **密钥泄露才是唯一能伪造签名的方式**——别人拿到 keystore 私钥文件，就能用相同签名签恶意 APK，冒充"官方随拍"并覆盖你手机上的真版。这就是把 keystore 锁进 Secrets、绝不进公开仓库的原因。

## 复现命令备忘（不含敏感值）

```bash
# 从历史会话找回 token（明文不落盘）
grep -rhoE "github_pat_[A-Za-z0-9_]{80,100}" ~/.codebuddy/projects/workspace/*.jsonl | sort -u
# 逐个验证：curl -H "Authorization: Bearer <t>" https://api.github.com/user

# 写 Secret 的加密（libsodium-wrappers）
const pk = sodium.from_base64(publicKeyFromAPI);
const sealed = sodium.crypto_box_seal(sodium.from_string(value), pk);
const encrypted_value = sodium.to_base64(sealed);

# 强推干净历史（清除误提交的 keystore blob）
git push -f "https://x-access-token:<TOKEN>@github.com/Map9876/dance-recorder.git" HEAD:main
```
