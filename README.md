# GboardHook · Modern Xposed

自定义 Gboard 剪贴板的显示条数和保留时间。例如，想显示最近 **20 条**、保留 **7 天**，在模块里分别填写 `20` 和 `604800000` 即可。

这是 [chenyue404/GboardHook](https://github.com/chenyue404/GboardHook) 的非官方适配版，基于上游 1.4.0，改用 [libxposed](https://github.com/libxposed/api) 的现代模块接口。模块只调整 Gboard 的剪贴板行为，不会恢复已删除的记录。

## 安装与启用

- Android 8.0（API 26）及以上，且系统版本受所用框架支持。
- 需要支持 **Modern Xposed API 101 或更高版本**和远程偏好设置的框架，目标 API 为 **102**。仅支持旧版 XposedBridge 的框架不适用。
- 已通过 Debug 和 Release 构建；尚未在真机验证剪贴板行为。Gboard 更新可能改变内部方法，导致部分设置失效。

> 本版沿用原版包名 `com.chenyue404.gboardhook`。如果签名不同，无法覆盖安装。请先记下原设置，再卸载旧模块并安装本版。无需卸载 Gboard。旧版配置不会自动迁移。

1. 安装模块 APK，在 LSPosed 中启用 **GboardHook**，作用域只勾选 **Gboard**（`com.google.android.inputmethod.latin`）。
2. 打开 GboardHook，填写容量和保留时间，点击「应用」。
3. 在跳转的应用详情页强行停止 Gboard，再点开任意输入框唤起键盘。确保 Gboard 自带的剪贴板已开启。
4. 连续复制几段不同的测试文本，打开键盘的剪贴板面板检查显示条数。

## 设置

| 选项 | 默认值 | 说明 |
| --- | --- | --- |
| 剪贴板容量 | `10` | 希望面板显示的记录条数 |
| 保存时间 | `259200000` | 单位为毫秒。1 小时为 `3600000`，1 天为 `86400000`，默认 3 天 |
| 忽略包名限制 | 关闭 | 仅改包名的 Gboard 需要开启，同时在 LSPosed 中选择对应包名，并手动重启该应用 |
| Log 开关 | 关闭 | 仅排查问题时开启。日志包含查询参数，分享前请检查并脱敏 |

保留时间越长，验证码、地址等敏感信息就可能在剪贴板中停留越久。请按需设置，并及时删除敏感记录。

## 常见问题

**「应用」按钮是灰色的？** 检查模块是否已启用、框架是否支持现代 API，再重新打开模块。设置页需要连接框架服务才能读写配置。

**仍然只显示 5 条？** 确认作用域正确，强行停止并重新唤起 Gboard。如果更新 Gboard 后才出现问题，反馈问题时请提供 Android、框架和 Gboard 的版本，以及设置值和复现步骤。不要附上实际剪贴板内容。

## 从源码构建

使用 JDK 21、Android SDK Platform 37 和 Build Tools 37.0.0。项目自带 Gradle Wrapper，请先配置 `ANDROID_HOME` 或 `local.properties` 中的 `sdk.dir`。

```sh
git clone https://github.com/flechazo-crushed/GboardHook.git
cd GboardHook
./gradlew assembleDebug assembleRelease
```

APK 位于 `app/build/outputs/apk/` 下的 `debug/` 和 `release/` 目录。未配置 `app/AndroidKeystore/keystore.properties` 时，两种构建均使用本机调试签名。需要长期覆盖更新时，请保管并使用同一签名密钥，不要将密钥或密码提交到仓库。

## 实现与许可

入口由 `META-INF/xposed/` 声明，`PluginEntry` 在 `onPackageReady` 中注册拦截器。设置页通过 [libxposed Service](https://github.com/libxposed/service) 共享配置。[DexKit](https://github.com/LuckyPray/DexKit) 用于定位 Gboard 内部的配置和保留时间方法。为兼容上游的条数调整逻辑，模块在命中时将 `enable_clipboard_entity_extraction` 和 `enable_clipboard_query_refactoring` 返回值设为 `false`。

感谢原作者 [chenyue404](https://github.com/chenyue404)。本项目沿用上游的 [GNU GPL v3](LICENSE) 许可证。
