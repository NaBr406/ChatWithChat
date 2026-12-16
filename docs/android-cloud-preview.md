# Android 云会话并装调试

这是独立 Android 调试客户端。它不包含服务端，不迁移手机本地对话，不影响常规直连配置。调试仅用合成账号与消息，不输入真实密码、模型密钥或私密聊天。

## 构建与安装

在准备好 Android SDK 36 和项目要求的 JDK 后，构建 ARM64 并装调试包：

```bash
./gradlew -PcwcCloudLabParallel=true -PchatWithChatApkAbi=arm64-v8a :app:assembleDebug
```

安装 `app/build/outputs/apk/debug/app-debug.apk`。只有显式打开 `cwcCloudLabParallel` 时，调试包名才是 `cn.nabr.chatwithchat.cloudlab`，可与正式 CWC 共存。同签名的旧并装调试包会被更新；不要为安装调试包卸载正式版。正式 Release 不含云调试入口。

## 连接自己的本机私有预览

1. 如已具备兼容的本机测试服务，确认它使用 `https://127.0.0.1:8787`。用可信 USB 将手机接到运行该服务和 ADB 的电脑，确认设备和调试授权，执行 `adb reverse tcp:8787 tcp:8787`。
2. 仅把公开 `certificate.pem` 传到手机，不传私钥、服务状态目录或账号文件。在可信电脑上取得证书指纹：

   ```bash
   openssl x509 -in certificate.pem -noout -fingerprint -sha256
   ```

3. 打开「CWC 云会话 · 并装调试」，选「私有 HTTPS（ADB）」，打开该证书并粘贴从可信电脑独立取得的 SHA-256 指纹。匹配后才用该预览生成的合成邮箱与密码登录。更换证书后需要重新核对；不会添加系统信任，也不会回退明文 HTTP。

这是固定地址的 USB 开发路径，不支持任意服务器、域名、端口或公网代理。旧测试令牌和明文账号模式均为单独的本机调试入口。归档会话显示为只读，不能发送或操作生成流。结束后可用 `adb reverse --remove tcp:8787` 移除本次映射。
