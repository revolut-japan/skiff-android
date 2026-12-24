# Security Policy / 安全策略 / 安全政策

> **简体中文 | 繁體中文 | English** — 请按需用任意一种语言阅读（請依需求以任一語言閱讀 / Please read in any language as needed）。

## 支持的版本 / 支援的版本 / Supported Versions

| 版本 / Version | 支持 / 支援 / Supported |
| ------- | ------------------ |
| 1.2.x   | :white_check_mark: |
| < 1.2   | :x:                |

## 报告漏洞 / 回報漏洞 / Reporting a Vulnerability

请通过仓库 **Security → Report a vulnerability** 私下提交，不要在公开 issue 中披露。
請透過儲存庫 **Security → Report a vulnerability** 私下提交，請勿在公開 issue 中揭露。
Please report privately through **Security → Report a vulnerability**, not in a public issue.

请附上版本号、Android 版本和复现步骤，并先移除服务器地址、密码和私钥。
請附上版本號、Android 版本與重現步驟，並先移除伺服器位址、密碼與私鑰。
Include the app and Android version and steps to reproduce. Remove server addresses, passwords and private keys first.

## 设计要点 / 設計要點 / Design Notes

- 全部数据以 AES-256-GCM 加密，密钥由 Android Keystore 保管，不参与系统云备份。
  全部資料以 AES-256-GCM 加密，金鑰由 Android Keystore 保管，不參與系統雲端備份。
  All data is AES-256-GCM encrypted with a key held by Android Keystore and is excluded from system cloud backup.
- 首次连接记录主机指纹（TOFU），指纹变化时拒绝连接。
  首次連線記錄主機指紋（TOFU），指紋變更時拒絕連線。
  Host keys are pinned on first use; changed keys are refused.
- 备份文件使用 PBKDF2-HMAC-SHA256（210,000 次）派生密钥，强度取决于你设置的密码。
  備份檔使用 PBKDF2-HMAC-SHA256（210,000 次）衍生金鑰，強度取決於您設定的密碼。
  Backups derive their key with PBKDF2-HMAC-SHA256 (210,000 rounds); choose a strong password.
