# SSH 密钥 SSH keys

设置 → SSH 密钥。Settings → SSH keys.

| 操作 Action | 说明 Description |
|---|---|
| 导入文件 Import file | 支持 OpenSSH、PEM、PKCS#8、PuTTY `.ppk`（v2 / v3），带口令的会要求输入 |
| 粘贴 Paste | 粘贴 `-----BEGIN …` 开头的完整私钥 |
| 生成 Generate | Ed25519（推荐）或 RSA 4096 |
| 安装到服务器 Install | 相当于 `ssh-copy-id`：写入 `~/.ssh/authorized_keys`，用密钥试登录成功后才切换 |
| 复制公钥 Copy public key | 用于手动添加到服务器或云控制台 |

- 请选择**私钥**文件，不是 `.pub`。Pick the **private** key, not the `.pub` file.
- 同一把密钥重复导入只保留一份。Importing the same key twice keeps one entry.
- 私钥和口令只加密保存在本机；导出加密备份时会包含它们。
  Private keys and passphrases stay encrypted on the device and are included in encrypted backups.
- 从电脑传密钥时，用完请删除下载目录里的副本。
  After importing, delete the copy left in your Downloads folder.
