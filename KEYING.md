# ShizukuRunner / 光实验室 (adb 仓) 签名密钥台账（按 2026-12-24 用户指令"每个仓库的 keystore 都留存到对应仓库"建立）

## 现行密钥

| 文件 | 别名 | 口令 | 证书主体 | 用途 |
|---|---|---|---|---|
| `shizukurunner_mod.p12` | `runnerglm1` | `runner-glm-2026` | CN=ShizukuRunner Mod-GLM, O=Longyun, C=CN | ShizukuRunner v17-m1 起的融合版签名（RSA 2048, PKCS12, 有效期 36500 天） |
| `guanglab_mod.p12` | `guangglm1` | `guang-glm-2026` | CN=GuangLab Mod-GLM, O=Longyun, C=CN | 光实验室 1.60-m1 起的增强版签名（RSA 2048, PKCS12, 有效期 36500 天） |

## 说明
- 原版 ShizukuRunner_81963.apk (versionCode 17) 与原版光实验室（Yukstarlight 上游）的签名均不可得（第三方原作），改造版一律新钥签名，覆盖安装原版需先卸载。
- 沙箱实例会蒸发——本文件与 .p12 一并入库（主仓 workspace + adb.quan.xian.zhi.xie 仓），不再重演 fiinote 两代密钥失窃教训。
- guanglab_mod.p12 证书 SHA256 指纹: F0:92:8D:12:37:97:5E:48:CF:D0:14:BD:24:E7:DD:46:A7:C1:A5:03:B1:43:A5:E1:0A:39:83:F9:B0:05:BE:3D
- shizukurunner_mod.p12 证书 SHA256 指纹: 63:B9:43:FA:7B:96:05:ED:1C:EF:72:B4:F2:1C:C2:E6:01:F1:F7:AB:51:6A:B4:CB:CD:1A:52:54:08:3F:BC:32
