# 编译与发布 Build and release

需要 JDK 17、Android SDK 35、Gradle 8.10。Requires JDK 17, Android SDK 35 and Gradle 8.10.

```bash
gradle testReleaseUnitTest assembleRelease
```

## 签名 Signing

设置以下环境变量后使用自己的密钥（PKCS#12，别名 `skiff`），否则使用调试签名。
Set these to sign with your own key (PKCS#12, alias `skiff`); otherwise the debug key is used.

| 变量 Variable | 内容 Content |
|---|---|
| `SKIFF_KEYSTORE` | 密钥库路径 keystore path |
| `SKIFF_KEYSTORE_PASSWORD` | 密码 password |

在 GitHub Actions 中对应 Secrets：`SKIFF_KEYSTORE_B64`（base64 内容）与 `SKIFF_KEYSTORE_PASSWORD`。
In GitHub Actions use the secrets `SKIFF_KEYSTORE_B64` and `SKIFF_KEYSTORE_PASSWORD`.

## 发布 Release

1. 修改 `app/build.gradle.kts` 的 `versionName`，在 `CHANGELOG.md` 增加对应小节。
2. 推送同名标签，例如 `git tag v1.1.0 && git push origin v1.1.0`。测试通过后自动创建 Release。

Bump `versionName`, add a `CHANGELOG.md` section, push the matching tag. The release is published once all tests pass.
