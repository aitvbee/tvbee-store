<p align="center">
  <img src="docs/images/banner.jpg" alt="星选 TV：精选 GitHub 上的 Android TV 应用，让电视机变得无比好玩" width="100%">
</p>

<h1 align="center">星选 TV</h1>

<p align="center"><b>精选 GitHub 上的 Android TV 应用，让电视机变得无比好玩。</b></p>

<p align="center">
  <a href="https://github.com/aitvbee/tvbee-store/releases/latest"><img alt="最新版本" src="https://img.shields.io/github/v/release/aitvbee/tvbee-store?label=%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC&color=0a84ff"></a>
  <img alt="Android TV 8.0+" src="https://img.shields.io/badge/Android%20TV-8.0%2B-34c759">
  <img alt="90 款精选应用" src="https://img.shields.io/badge/%E7%B2%BE%E9%80%89%E5%BA%94%E7%94%A8-90%20%E6%AC%BE-ff9f0a">
  <a href="LICENSE"><img alt="MIT" src="https://img.shields.io/badge/license-MIT-8e8e93"></a>
</p>

<p align="center">
  <a href="https://ghfast.top/https://github.com/aitvbee/tvbee-store/releases/latest/download/xingxuan-tv.apk"><b>国内加速下载</b></a>
  &nbsp;·&nbsp;
  <a href="https://github.com/aitvbee/tvbee-store/releases/latest/download/xingxuan-tv.apk">GitHub 下载</a>
  &nbsp;·&nbsp;
  <a href="#安装">安装教程</a>
</p>

GitHub 上藏着一大批好玩的电视应用：没有广告的 YouTube 和 B 站客户端，把书房电脑里的游戏串流到客厅的 Moonlight，
自建家庭影院的 Jellyfin，开箱即玩的复古游戏模拟器……可它们散落在各个仓库里，国内下载慢，挑安装包还得分清 CPU 架构。
**星选 TV 把它们一款款挑出来，配上中文介绍和截图，装进一个拿遥控器就能逛的应用商店。**

<p align="center"><img src="docs/images/home.jpg" alt="星选 TV 首页" width="100%"></p>

## 电视还能这么玩

| 专题 | 装上之后 |
|---|---|
| **客厅变游戏厅** | Moonlight、Artemis 把 PC 游戏串流到大屏；Lemuroid、Flycast、Azahar 等模拟器接上手柄就能玩 |
| **清爽影音客户端** | SmartTube、BBLL、NewPipe 等面向大屏优化的开源客户端 |
| **自建家庭影院** | Jellyfin 全家桶，NOVA 等本地、局域网播放器 |
| **电视工具箱** | LocalSend 隔空传文件，TV Bro 浏览器、电视输入法、文件管理 |
| **换一块干净桌面** | GenTV 等没有开机广告的电视桌面 |

## 为什么用星选 TV

- **90 款精挑细选**：每款都有中文简介、截图和分类，8 个专题合集，还有 GitHub Star 排行和最近更新。
- **一键安装，自动更新**：自动挑对 CPU 架构的安装包，下载、校验、安装一气呵成；装过的应用出了新版本会提醒你。
- **国内也下得动**：默认走加速镜像，下载后按 GitHub 提供的 SHA-256 逐字节校验，镜像没法掉包。
- **原汁原味的开源应用**：安装包直接来自各项目自己的 GitHub Releases，星选 TV 不修改、不二次打包。
- **为遥控器而生**：参照 tvOS App Store 的大屏交互，焦点清晰、动效细腻；内存小的老盒子会自动切到轻量模式。

<table>
  <tr>
    <td width="50%"><img src="docs/images/collections.jpg" alt="专题合集"></td>
    <td width="50%"><img src="docs/images/detail.jpg" alt="应用详情"></td>
  </tr>
  <tr>
    <td align="center">专题合集：一类应用一次装齐</td>
    <td align="center">详情页：简介、Star、版本、大小一目了然</td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/images/games.jpg" alt="游戏分类"></td>
    <td width="50%"><img src="docs/images/charts.jpg" alt="Star 排行与分区"></td>
  </tr>
  <tr>
    <td align="center">分类浏览：影音、游戏、工具</td>
    <td align="center">Star 排行、游戏专区、最近更新</td>
  </tr>
</table>

## 安装

第一次需要手动安装，之后星选 TV 会自己检查新版本并提示更新。

**下载**（约 5 MB，Android 8.0 及以上的电视 / 盒子）

- 国内加速：<https://ghfast.top/https://github.com/aitvbee/tvbee-store/releases/latest/download/xingxuan-tv.apk>
- GitHub：<https://github.com/aitvbee/tvbee-store/releases/latest/download/xingxuan-tv.apk>

**装到电视上**（任选一种）

1. **U 盘**：在电脑上下载安装包，拷到 U 盘，插到电视上，用电视自带的文件管理器打开安装包安装。
2. **手机推送**：手机和电视连同一个 Wi-Fi，用当贝助手、悟空遥控器这类投送应用把安装包发到电视上安装。
3. **电视上直接下载**：电视有浏览器或下载器的话，输入上面的「国内加速」地址下载后安装。
4. **adb**（开发者）：在电视的开发者选项里打开网络调试，然后

   ```bash
   adb connect <电视的IP>:5555
   adb install xingxuan-tv.apk
   ```

**允许安装未知来源应用**：电视第一次装星选 TV、以及星选 TV 第一次帮你装应用时，系统会要求允许「未知来源」。
各品牌位置不同，一般在「设置 › 安全与限制 › 未知来源」或「设置 › 应用 › 特殊应用权限 › 安装未知应用」，把对应应用的开关打开。

**之后的更新**：有新版本时星选 TV 会弹窗提示，按「立即更新」即可；也可以按遥控器菜单键进「已安装与更新」查看。

## 隐私

星选 TV 用友盟+ 匿名统计页面访问和应用安装情况，并在崩溃时上报崩溃日志，用于改进精选内容和修复问题，可以在「已安装与更新」页底部关闭。
详见 [PRIVACY.md](PRIVACY.md)。

## 免责声明与版权说明

本项目为开源 Android TV 应用目录与安装工具客户端：

- 本仓库的 **MIT 许可证仅适用于本项目的原创源代码**；第三方应用的名称、图标、截图、商标及安装包版权均归各自原项目与权利人所有，仅作介绍与识别用途。
- 公开仓库仅内置纯开源社区应用索引作为离线兜底目录，安装包均直指原项目公开的 GitHub Releases（按 SHA-256 校验），本仓库不修改、不二次打包任何第三方应用。
- 各应用的功能、内容与合规性由其各自开发者负责，请遵循所在地的法律法规使用。
- **版权与下架通道**：如任何权利人认为某项收录、图标、截图或文案涉及侵权或不当展示，请直接在 [Issues](https://github.com/aitvbee/tvbee-store/issues) 提交说明，我们将在核实后第一时间移除处理。

本项目原创源码以 MIT 许可证开源，见 [LICENSE](LICENSE)。

---

以下是开发文档。

- 技术栈：Kotlin · Jetpack Compose（foundation，无 Material）· OkHttp · Coil 3 · kotlinx.serialization
- 最低 Android 8.0（API 26），在当贝 DBB3 Pro（Android 9 / armv7）上调试
- README 配图在 `docs/images/`：截图是真机 `adb exec-out screencap -m 0 -p` 截的 1920×1080，顶部横幅由 HTML 渲染。

## 目录

```
tools/apps.json          精选清单：每款应用的分类、中文简介、要匹配的 APK 文件名规则、首页编排
tools/build_catalog.py   生成 app/src/main/assets/catalog.json + tiles/（见下）
tools/make_brand.py      生成本应用的图标、电视横幅、主视觉图（图形源文件由 tools/brand/gen_svg.py 生成）
tools/release.sh         发布新版本到 GitHub Releases（星选 TV 据此自更新）
tools/publish_catalog.sh 发布精选目录到仓库的 catalog/（星选 TV 每次启动读取，改内容不用发 APK）
app/src/main/java/com/xingxuan/tv/
  data/      目录模型、GitHub 实时刷新、按 CPU 架构挑选 APK
  install/   下载 → SHA-256 校验 → PackageInstaller 安装 / 更新 / 卸载
  ui/        tvOS 风格的焦点系统、组件和各页面
```

## 更新精选目录

```bash
python3 tools/build_catalog.py            # 全部重建（需要已登录的 gh CLI）
python3 tools/build_catalog.py moonlight  # 只更新某几款
python3 tools/build_catalog.py --retile   # 只用缓存的横幅重画磁贴，不联网
python3 tools/build_catalog.py --artwork  # 只重新挑详情页背景图、重画模糊底图（不读 APK）
```

脚本对每款应用：读 GitHub API 的仓库数据和 Releases，挑出最新的、文件名符合 `include` 规则的 APK；
**用 HTTP Range 只读取 APK 里的 `AndroidManifest.xml` 和 `resources.arsc`**（不下载整个包），交给 `aapt2 dump badging`
得到包名、版本号、最低系统、是否为电视应用、支持的 CPU 架构，以及电视桌面横幅；横幅（没有就用启动图标）被画成 16:10 磁贴。
GitHub 上发布了 APK 的项目才会被收录。
同一时间只能跑一个 `build_catalog.py`（`tools/.cache/build.lock`，第二个会直接退出）；`catalog.json` 原子写入，
`--artwork` 每处理完一款就保存一次，中途被打断也不丢已完成的部分。跑完会检查每款应用是否都指向了自己的模糊底图，缺了会列出来。

详情页顶部背景（1920×760）分两层：
- **背景图 `hero`**：依次找 `apps.json` 里手动指定的 `hero` → 仓库 fastlane 的 `tvScreenshots`
  → 仓库里的横屏截图（`screenshots/`、`docs/` 等，跳过图标、二维码、手机/平板截图），要求宽 ≥ 960、宽高比 1.55–2.6、
  不是近乎空白的图。商店宣传图（featureGraphic）和电视横幅不用：它们基本是放大的应用名，正好压在页面标题后面。选中的图记成 jsDelivr 地址，运行时联网加载。`heroSource` 字段记录来源，方便复查。
  仓库没有 `tvScreenshots` 时，详情页「预览」栏也用这批横屏截图（最多 6 张，重复导出的同一画面只留一张，`screenshotSource: "repo"`）。
  仓库文件列表缓存在 `tools/.cache/trees/`，下载过的图缓存在 `tools/.cache/hero-src/`，重跑 `--artwork` 基本不联网；
  想重新扫描仓库就删掉对应缓存。GitHub 连不上时，该应用保留原来的背景图和截图，不会被清空。
  某款应用挑得不好，就在 `apps.json` 里给它写 `"hero": "<图片 URL 或 assets 内路径>"`，或 `"hero": "none"` 只用模糊底图。
  仓库里混进了不是应用界面的图（Logo 启动图、项目封面、宣传页、别人视频的画面），用 `"skipShots": ["<路径片段>", …]` 排除，
  预览图和背景都不会再选它。挑完图最好把结果拼成一张表人工过一遍。
- **模糊底图 `ambient`**：每款应用都有，由磁贴生成（有电视横幅就直接模糊横幅，图标类磁贴取主色和两个相邻色相做柔和色块），
  过暗的会提亮，保证上面的深色文字看得清。640×254，打进 APK（全部约 0.6 MB）。

## 运行时

- 打开应用时先读远程精选目录（见「运营：调整精选内容」），没变就是一个 304。
- Star 数和各应用的最新版本由 GitHub Actions 每天写进远程目录（见「每日刷新」），电视平时不调 GitHub API。
  只有手上的目录超过 3 天没刷新（Actions 停了，或 CDN 连不上只能用打包的目录）时，才自己通过 GitHub API 刷新，
  两次至少隔 12 小时（未登录 60 次/小时的限额，遇到 403 立即停止）。
- 下载线路默认走加速镜像 `ghfast.top`（这台盒子所在网络直连 github.com 不通）。只有 GitHub 为文件提供了 SHA-256 时才走镜像，
  下载完逐字节校验，镜像无法替换文件；没有校验值的老版本安装包先直连，连不上才退到镜像。可在「已安装与更新」页（遥控器菜单键）切换线路。
- 遥控器：方向键移动焦点，OK 打开 / 获取，长按 OK 弹出快捷菜单（打开、更新、卸载、源码仓库二维码），返回键逐级返回并回到标签栏，菜单键进入「已安装与更新」。详情页里从下面回到最上面一行时，焦点总是落在获取 / 更新 / 打开按钮上。

## GenTV 桌面内容（Gen 扩展）

星选 TV 实现了 GenTV 桌面开放协议 GHCP 1，是一个 Gen 扩展：在 GenTV「控制中心 › Gen扩展 › 我的扩展」里允许星选 TV 显示内容，
再把它的图标放进第一行（程序坞），图标获得焦点时，桌面壁纸上会浮出星选的卡片：

- **四栏宫格**（GenTV 声明支持 `mediaGrid` 时，模板 `media_grid`）：竖版专题卡（专题合集按天轮换）、上下两张编辑精选（还没装的应用，按天轮换）、
  「GitHub 星标榜」（目录里 Star 最多的 3 款）和「本周黑马」两张列表卡。目录没有 Star 增长数据，黑马取星标榜以外、
  最近 7 天发过新版本的应用（不足 3 款放宽到 30 天）里 Star 最多的 3 款。顶部只有「今日推荐」一行标题。
- **单行**（旧版 GenTV，模板 `media_row`）：6 张应用卡，本周焦点打头，其后是编辑精选和合集。
- 单行样式里，有新版本的已安装应用排在最前（标题「N 款应用可以更新」，卡片写「可更新 · 旧版本 → 新版本」）；宫格里不再单独提示更新。

在图标上按上进入卡片：宫格先落在专题卡，上下在本栏内移动，左右换栏，栏底再按下回到图标。应用卡按 OK 打开详情页（`actionId` 为 `app:<id>`），
专题卡打开专题列表（`topic:<id>`）。只提供数据和封面，不带背景，文字、样式与动效都由 GenTV 负责。

| 部分 | 位置 |
|---|---|
| 协议元数据 | `MainActivity` 上的 `com.gentv.tv.home.PROTOCOL_MAJOR` / `CONTENT_SERVICE` |
| 内容服务 | `ghcp/GenHomeService.kt`：只应答 Android 分配的 UID 属于 `com.gentv.tv` 的请求；应答本身不联网，新进程先回上次的快照（按样式分别保存），随后重算；应答后在后台刷新 GitHub 数据（见下） |
| 快照内容 | `ghcp/GenHomeContent.kt` |
| 卡片封面 | `ghcp/TileProvider.kt`：不导出的只读 Provider，按目录前缀只授权给 GenTV。封面不写字，按 GenTV 的解码上限和裁切比例合成：`tiles/` 单行卡 380×300、`icons/` 宫格小卡和列表缩略图直接用 16:10 应用磁贴、`topics/` 竖版专题卡 480×600（杂志专题风：专题渐变色底，专题内应用磁贴排成一面倾斜的应用墙铺满下部并出血，顶部渐隐回专题色给标题留位置，叠一层淡颗粒）。URI 带构建号和封面设计版本，改了画法不会读到旧缓存 |
| 跳转 | `MainActivity`（`singleTask`）在 `onCreate` / `onNewIntent` 读取 `com.gentv.tv.home.ACTION_ID`，未知 id 直接忽略 |

首页卡片的数据：专题、编辑精选和专题里的应用来自打包的精选目录，随星选发版更新，每天轮换展示；Star 数、最新版本和发布时间来自每天刷新的远程目录。
目录超过 3 天没刷新时，打开星选或 GenTV 来要内容（在回复之后，后台进行）会改由电视自己调 GitHub API 刷新，两次成功刷新至少隔 12 小时；
碰到 GitHub 限流（未登录每小时 60 次）就停下，至少 1 小时后再试，已经拿到的部分照样保存。刷新结果下次聚焦时显示，不会让卡片闪一下重新加载。

已在当贝 DBB3 Pro 上验证。GenTV 3.7.20 上验证了单行样式：冷启动、杀进程后再聚焦、卡片焦点、OK 跳转（冷 / 热）和返回。
加了 `media_grid` 的 GenTV 3.7.21 调试构建上验证了四栏宫格：各栏之间和到程序坞的焦点移动、列表行打开详情页；专题卡打开专题列表在之前的宫格版本上验证过。

## 安装未知来源应用的授权

Android 8+ 需要允许「星选 TV」安装未知来源应用。应用会引导到系统设置；当贝等精简过的系统没有单独的授权页，
会改为打开「安全和限制 › 未知来源」。也可以用 adb 一次性授权：

```bash
adb shell appops set com.xingxuan.tv REQUEST_INSTALL_PACKAGES allow
```

## 性能与低配盒子

- 日常使用请装 **release 包**。调试包没有编译优化，Compose 在调试包里要慢好几倍，盒子上会明显卡顿。
- release 包自带基准配置文件（`app/src/main/baseline-prof.txt`）。装好后系统会在空闲时预编译。用 adb 装的可以手动立即编译：
  `adb shell cmd package compile -f -m speed-profile com.xingxuan.tv`
- 焦点动画（放大、阴影、标签下移变色）只在绘制阶段读取动画值，动画过程中不会重新组合或重新布局界面。
- 标签页建好后常驻，切换只做透明度和位移动画；焦点在标签上停稳后才切页，快速划过不会建中间的页。
  启动后空闲时逐个预建其余标签页（轻量模式不预建）；打开详情时标签页也保留，返回时焦点回到原来的元素。
- 标签页之间切换是新旧两层互补淡化（透明度之和始终为 1），中途不会露出背景造成闪白。
- 从标签页打开详情 / 列表：新页面带自己的不透明底色，在保持完整绘制的标签层上淡入并从 94% 放大到 100%，标签层同时略微后退；
  动画等新页面画出头几帧再开始计时，盒子上构建页面的几帧卡顿不会吃掉动画。淡化中的层按整层合成，卡片阴影跟着一起淡，
  不会留下旧页面卡片的轮廓。
- 焦点在磁贴上停留 350 毫秒就预取它的详情大图，按固定尺寸请求，打开详情时直接命中内存缓存；
  大图未到之前，顶部先显示打包在 APK 里的模糊底图（再往下是应用主色渐变）。
- 内存不超过约 1.4 GB 的盒子（包括 512 MB 盒子和系统标记为低内存的设备）会自动切到轻量模式：
  - 磁贴静止时不画阴影
  - 图片不做淡入
  - 图片用 16 位色，图片缓存缩小
  - 可以用 `adb shell am start -n com.xingxuan.tv/.MainActivity --ez lite true` 在高配盒子上强制开启，方便测试。

## 构建

```bash
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease   # 已开启 R8；用 keystore.properties 指向的正式密钥签名（没有就退回 debug 密钥）
```

## 自更新与发布

星选 TV 从 [aitvbee/tvbee-store](https://github.com/aitvbee/tvbee-store) 的 GitHub Releases 更新自己：

- 每次启动读仓库里的 `update/latest.json`（`release.sh` 发布时写入并推送）：先走
  `https://cdn.jsdelivr.net/gh/aitvbee/tvbee-store@main/update/latest.json`，再走 ghfast 镜像的 raw.githubusercontent。
  不占 GitHub API 额度，没变就是一个 304。两个都读不到时才退回 `GET https://api.github.com/repos/aitvbee/tvbee-store/releases/latest`
  （成功后 6 小时内不再查）。标签 `vX.Y.Z` 比当前 `versionName` 新，就算有更新。
- 每个新版本第一次发现时弹出一次更新提示（苹果风格的居中弹窗：图标、版本、大小、更新说明前三条，「立即更新」/「稍后」）；
  点了「稍后」以后，在「已安装与更新」页（菜单键）顶部还能再打开。
- 下载走和其他应用一样的线路、SHA-256 校验，再交给系统安装界面（不走后台会话：覆盖安装自己会结束进程，
  只有系统安装界面装完后的「打开」能把星选 TV 带回来；当贝会丢掉发给清单接收器的 `MY_PACKAGE_REPLACED`）。
- 下载的包签名和已装的不同，会在交给系统之前直接提示，不会让系统安装界面报一句含糊的失败。

**签名**：自更新要求每个版本都用同一把密钥签名。正式密钥是 `~/.xingxuan/xingxuan-release.jks`（PKCS12，别名 `xingxuan`，
证书 `CN=XingXuan TV`，SHA-256 `da79be6c f798df64 30df199d 6924dd7c 4cdd6acf 3e01bc67 8a7e5178 ca4595c7`），
密码在项目根目录的 `keystore.properties` 里（不提交，权限 600）。**这两个文件要一起备份**（比如密码管理器里存一份）：
丢了就再也发不出能覆盖安装的新版本，所有电视只能卸载重装。换电脑时把两者拷过去，`storeFile` 改成新路径即可。
没有 `keystore.properties` 时 release 包会退回 debug 密钥签名，`tools/release.sh` 会提示，这种包不要发布。

**发布身份（铁律）**：这个仓库的提交、推送、Release、目录和 `latest.json` 一律以 **aitvbee** 的身份发布。
`tools/owner.sh` 被 `release.sh` 和 `publish_catalog.sh` 引用：gh 只取 `aitvbee` 的令牌（`gh auth token -u …`，
不管 gh 当前切在哪个账号，没登录就停下），并核对账号 ID 和用户名，对不上就停下；git 作者和提交者固定为 `aitvbee <368998826+aitvbee@users.noreply.github.com>`，
不用电脑的全局身份；`.git/hooks/pre-push` 拒绝推送任何不是它写的提交。每日刷新的 Actions 提交也署这个名字。
手动提交前先 `source tools/owner.sh && owner_git`。

**发布新版本**（需要 gh 里登录了 `aitvbee`，且项目目录是这个仓库的 git 克隆）：

```bash
tools/release.sh 0.3.1 notes.md     # 改版本号 → 打 release 包 → 创建 Release v0.3.1 并上传 dist/xingxuan-tv-v0.3.1.apk
tools/release.sh 0.3.1 --dry-run    # 只改版本号、打包，不发布
```

每次打包还会把混淆映射存成 `dist/mapping-v0.3.1.txt`。**发布后把它上传到友盟 U-APM**（应用 XXTV →「设置管理」→「符号表管理」，选对应版本），
崩溃堆栈才能显示原来的类名、方法名和行号；没上传时堆栈里是 `e2.run(Unknown Source:83)` 这样的混淆名。
本地还原：`~/Library/Android/sdk/cmdline-tools/latest/bin/retrace dist/mapping-v0.3.1.txt 堆栈.txt`。

`notes.md` 里用 `- ` 开头的条目写更新说明，前三条会显示在电视的更新弹窗里（`#` 标题行不显示）。
GitHub 会给上传的文件算 SHA-256，电视下载后按它校验。
Release 建好后脚本把版本信息写进 `update/latest.json`（标签、说明原文、安装包地址、大小、SHA-256），提交推送并刷新 jsDelivr 缓存；
推送失败时电视会退回 GitHub API 检查更新，补一次 `git push` 即可。

**目录签名**：电视经 CDN 和镜像（jsDelivr、ghfast.top）读的 `catalog/catalog.json` 和 `update/latest.json` 都带签名，
签名不对或没有签名就当这个来源不可用、换下一个，最后保留手上已有的数据。目录里写着每个安装包的下载地址和 SHA-256，
不签名的话镜像改一下目录就能让电视装任意 APK（首次安装没有「签名要和已装版本一致」这道保护）。

- 格式：`{"sig":"<base64>",` 接原始 JSON 去掉开头 `{` 的部分，还是一个普通 JSON 对象，文件和签名不会被 CDN 缓存拆开。
  签名是 ECDSA P-256 / SHA-256，覆盖原始 JSON 的每个字节（Ed25519 要 Android 13 才内置，所以没用）。
- 私钥 `~/.xingxuan/catalog-signing.pem`（不提交，权限 600）；公钥写在 `data/SignedJson.kt` 的 `KEYS` 里。
  **和 APK 签名密钥一起备份**：丢了的话，要发一版带新公钥的 APK，旧版电视从此读不到新目录。
- 签名工具 `tools/sign_json.py`（只用 openssl 命令）：`publish_catalog.sh`、`release.sh` 和每日刷新都会自动调用；
  签之前先用 `SignedJson.kt` 里的公钥验证，私钥不对就不写文件。手动核对：`python3 tools/sign_json.py --verify catalog/catalog.json`。
- GitHub Actions 的每日刷新需要仓库 secret `CATALOG_SIGNING_KEY`（私钥 PEM 全文）。没有它任务直接失败，不推送。
- 换密钥：先把新公钥加进 `KEYS` 发一版 APK，等大部分电视更新后再改用新私钥签名。
- 打包在 APK 里的目录和直连 api.github.com 的结果不需要签名（HTTPS 直达 GitHub）。

**本地测试**（不发 Release）：电脑上 `python3 -m http.server 8765` 放一份签过名的 `update/latest.json`，`adb reverse tcp:8765 tcp:8765`，再
`adb shell setprop debug.xingxuan.self_json http://127.0.0.1:8765/update/latest.json`，星选 TV 每次启动都会读它
（只认 127.0.0.1 / localhost；测完 `adb shell setprop debug.xingxuan.self_json "''"`）。
要测退回 API 的路径，改用 `debug.xingxuan.self_api http://127.0.0.1:8765` 指向假的 GitHub API，假接口只需要 `/repos/aitvbee/tvbee-store/releases/latest` 返回 `tag_name`、`body` 和一个 `assets` 条目
（`name`、`size`、`digest: "sha256:…"`、`browser_download_url`）。

## 统计与崩溃监控（友盟+ U-App / U-APM）

- 用友盟+ 统计（`com.umeng.umsdk:common:10.0.2`、`asms:1.8.7.2`，设备类型按盒子上报）。Google Analytics 在国内盒子上连不上，没有采用。
- AppKey 和渠道在项目根目录的 `analytics.properties`（不提交）：`umengAppKey=…`、`umengChannel=github`。没有这个文件时构建出的应用不做统计。
- **默认开启，不弹同意界面**（产品决定）。用户可以在「已安装与更新」页底部「匿名统计」里关闭，关闭后立即停止统计，之后启动也不再初始化 SDK。
  注意：国内应用商店上架审核一般要求首次启动征得同意后才初始化第三方统计 SDK，到时需要恢复同意流程。
- 上报的内容：页面（手动页面模式：`discover` `video` `games` `tools` `charts` `search` `detail` `collection` `category` `installed`），
  以及自定义事件。自定义事件要先在友盟后台「事件管理」里注册，报表才会统计：

  | 事件 ID | 参数 | 时机 |
  |---|---|---|
  | `app_open` | `source`（launcher / gentv） | 打开星选 TV |
  | `page_view` | `page`，以及 `app_id` / `collection_id` / `category` | 打开详情、专题、分类页 |
  | `install_start` | `app_id`、`update`（0/1）、`version` | 点获取 / 更新 |
  | `install_success` | `app_id`、`version` | 系统安装完成 |
  | `install_fail` | `app_id`、`reason` | 下载、校验或安装失败 |
  | `self_update_prompt` | `version` | 弹出星选 TV 更新提示 |
  | `self_update_install` | `version` | 星选 TV 交给系统安装新版本 |

- 发送策略是友盟默认的「启动时发送」：本次的事件在下次启动时上报。
- 调试：`adb shell setprop log.tag.XingXuanUM DEBUG` 后重启应用，logcat 里 `UMLog` / `MobclickAgent` 会打印初始化和发送结果
  （「本次启动数据: 发送成功!」）；用完 `adb shell setprop log.tag.XingXuanUM "''"`。

**崩溃监控（U-APM，`com.umeng.umsdk:apm:2.1.0`）**

- 和统计共用 AppKey，由同一次 `UMConfigure.init` 启动，所以统计开关也管它：用户关闭统计后，下次启动起不再收集崩溃。
- 只开了 Java 崩溃、Native 崩溃、异常退出和 ANR；卡顿、启动耗时、内存、网络、页面、电量、内存泄漏（会另起 `:u_heap` 进程抓堆）
  全部关掉（`Analytics.start()` 里的 `UMCrash.initConfig`），弱盒子上不值这个开销。不新增任何权限，APK 增加约 0.9 MB（两种 ARM 的原生库）。
- 崩溃发生时立刻上传到 `errnewlog.umeng.com`，传不上的下次启动再传。在 [U-APM 后台](https://apm.umeng.com/) 的应用 XXTV →「性能分析」→「崩溃分析」/「ANR 分析」查看。
- 测试：`adb shell setprop debug.xingxuan.crash_test 1` 后启动星选 TV，8 秒后主线程抛出「U-APM 测试崩溃」，一两分钟内后台能看到；
  测完 `adb shell setprop debug.xingxuan.crash_test "''"`。

## 运营：调整精选内容（远程目录）

收录哪些应用、文案、首页轮播（`featured`）、编辑精选（`picks`）、专题（`collections`）都在 `tools/apps.json`。
生成的目录除了打进 APK，还发布到 [aitvbee/tvbee-store](https://github.com/aitvbee/tvbee-store) 的 `catalog/` 目录，
电视上的星选 TV **每次启动**都去取，所以改内容不用发新版 APK（APK 只在功能代码改动时用 `tools/release.sh` 发）：

1. 编辑 `tools/apps.json`（加应用要写对 `include` 的 APK 文件名规则）
2. `tools/publish_catalog.sh <id…>`：
   - 先拉取仓库，用 `tools/sync_live.py` 把线上目录里每日刷新的 Star 数和新版本同步回打包的目录（发布不会把它们倒退回旧数据）；
   - 再跑 `build_catalog.py <id…>` 重建这几款（不写 id 就全量，约 8 分钟；`--no-build` 不联网重建）；
   - 然后 `build_catalog.py --curation`（不联网）把 `apps.json` 的文案、轮播、精选、专题应用到目录，并去掉已删除的应用及其图片；
   - 最后复制到 `catalog/`、写上 `schemaVersion` 和 `minAppVersion`、签名、更新 README 里的应用数，
     把 `catalog/`、`apps.json`、打包的目录和 README 一起提交推送，并请求 jsDelivr 刷新改过的文件。
   只改了文案或编排时用 `tools/publish_catalog.sh --no-build`；新加的应用先单独 `python3 tools/build_catalog.py <id>` 确认 `tv=True`。
3. 电视下次启动就是新目录（可以先打开 `https://cdn.jsdelivr.net/gh/aitvbee/tvbee-store@main/catalog/catalog.json` 核对）

脚本要求项目目录是这个仓库的 git 检出（origin 指向它）并有推送权限，否则直接退出，不动任何文件。

**电视怎么取**（`CatalogRepository.fetchRemote`）：

| 顺序 | 来源 |
|---|---|
| 1 | `https://cdn.jsdelivr.net/gh/aitvbee/tvbee-store@main/catalog/catalog.json`（国内可直连） |
| 2 | `https://ghfast.top/https://raw.githubusercontent.com/aitvbee/tvbee-store/main/catalog/catalog.json` |
| 3 | 上次成功取到的目录（`files/catalog-remote.json`，只在它的来源仍是上面两个之一时有效） |
| 4 | APK 里打包的 `assets/catalog.json` |

- 不走 GitHub API，不占 60 次/小时的额度。每次都带 ETag 去问服务器（`max-age=0`），没变就是一个 304；
  jsDelivr 自己按分支缓存最多 12 小时，所以发布脚本推送后要刷新它，否则电视要等缓存过期。
- 连不上就换下一个来源；内容有问题（JSON 坏了、`schemaVersion` 比应用认识的新、`minAppVersion` 比已装的版本高、没有应用、
  id 重复）就忽略这次，保留现在的目录。`featured` / `picks` / 专题里指向不存在应用的条目会被跳过。
- Star 数和各应用的最新版本由下面的每日刷新写进同一个 `catalog.json`。
- **图片**：APK 里有同名文件（`tiles/<id>.jpg`、`ambient/<id>.jpg`、`hero/…`）就用打包的，否则从 `catalog.json` 旁边的 CDN 地址加载
  （GenTV 桌面卡片同样）。所以已有应用的磁贴改了图、文件名不变时，要等下一版 APK 才会换；想立刻换就改个文件名。
- 目录格式有不兼容的改动时，把 `Catalog` 的 `SCHEMA` 加一并相应提高 `schemaVersion`；只是用到了新版应用才认识的字段，
  就用 `MIN_APP_VERSION=<versionCode> tools/publish_catalog.sh` 让旧版应用继续用老目录。

**每日刷新**（`.github/workflows/refresh-catalog.yml`）：GitHub Actions 每天北京时间 04:17 跑
`tools/refresh_catalog.py catalog/catalog.json`，更新每款应用的 Star / Fork / Issue 数、最后推送时间和最新 Release；
遇到新版本，用 runner 自带的 aapt2 远程读 APK 清单拿到 versionCode（读不到就用 `codeTag` 标明 versionCode 属于哪个旧版本，
电视下载后自己识别）。有变化（或超过 36 小时没写过）就提交、推送并刷新 jsDelivr。应用列表、文案和图片不动，仍由 `publish_catalog.sh` 发布；
两边都推送 `catalog.json`，撞上时以 `publish_catalog.sh` 发布的为准。
- 在仓库的 Actions 页面可以手动运行（Run workflow）；本地也能跑：`python3 tools/refresh_catalog.py catalog/catalog.json`（要 `gh` 已登录和 Pillow）。
- 一半以上的应用刷新失败（GitHub 出问题）时不写文件，保留原目录。
- 写出的目录用 secret `CATALOG_SIGNING_KEY` 签名（见「目录签名」）。

**本地测试**：电脑上把一份 `catalog/`（`catalog.json` 要签过名） 用 `python3 -m http.server 8765` 跑起来，`adb reverse tcp:8765 tcp:8765`，再
`adb shell setprop debug.xingxuan.catalog_url http://127.0.0.1:8765/catalog/catalog.json`，启动星选 TV 就会读它
（只认 127.0.0.1 / localhost）。测完 `adb shell setprop debug.xingxuan.catalog_url "''"` 并 `adb reverse --remove tcp:8765`；
测试时缓存下来的目录会因为来源不再有效被自动丢掉。

**注意**：目录决定了电视去哪个仓库下载什么 APK，能推送 `aitvbee/tvbee-store` 的人就能让电视装别的应用。
仓库的写权限要只给可信的人（必要时开分支保护）；下载的 APK 仍会按 GitHub 给出的 SHA-256 校验，并检查和已装版本签名是否一致。
