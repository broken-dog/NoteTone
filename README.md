# NoteTone

本项目是一个 Minecraft 插件，用于给服务器的音符盒设置自定义音色。

为每个自定义音色提供 ogg 音频文件，并配置所对应的方块，即可按原版的演奏逻辑播放对应音频。会先向客户端推送生成的资源包以支持播放。

---

## 特点

- 支持用原版音符盒播放自定义音色
- 支持多音色
- 可以为每个音色设置不同的触发方块（音符盒下方的方块）
- 能自动生成音频资源包
- 内置轻量 http 服务器以支持资源包下发

## 快速开始

### 运行环境

- Java 21+
- PaperMC 1.21.11（暂不保证在其他版本正常工作）


### 构建

```bash
./gradlew build
```

Windows 端：

```cmd
gradlew.bat build
```

产物位于 `build/libs` 目录下。

### 安装

- 把 jar 放进服务端的 plugins/ 目录并启动，自动生成 `plugins/NoteTone/` 目录存放配置。
- 首次启动还会生成 `plugins/NoteTone/instruments/` 目录用于存放音色文件，具体用法见下方配置说明。

## 配置

插件数据目录结构：

```text
plugins/NoteTone/
├── config.yml
└── instruments/
    └── <音色名>/
        ├── 00.ogg
        ├── ...
        └── 24.ogg
```

修改配置或音频文件后，执行 `/notetone reload` 生效。

### 音色配置

以 `piano` 为例：

1. 创建目录 `plugins/NoteTone/instruments/piano/`，放入 `00.ogg` ~ `24.ogg`，分别对应音高 0 ~ 24。
2. 在 `config.yml` 的 `instruments` 下添加映射：

```yml
instruments:
  piano:
    blocks:
      - DIAMOND_BLOCK
    volume: 0.8
```

- 音色名只允许小写字母、数字、下划线和连字符，目录名必须与键名一致。
- 采样需为 Ogg Vorbis，建议单声道、44100 或 48000 Hz。双声道也能播放，但可能失去方向感和距离衰减；超过两个声道或文件头无效的音高会被跳过。
- 缺少采样文件的音高会回退到原版音符盒；音高不完整时仍可正常使用。
- `blocks`：音符盒下方放置这些原版方块时使用该音色，方块名使用原版 ID（如 `DIAMOND_BLOCK`），不配置则无法通过音符盒触发。多个音色映射同一方块时，先配置的生效。音符盒上方放置头颅时仍保留原版行为。
- `volume`：可选，范围 `(0, 1]`，默认 `1.0`。

### 资源包与内置 HTTP 服务

`config.yml` 的 `resource-pack` 节各项配置：

| 配置项 | 默认值 | 用途 |
| --- | --- | --- |
| `required` | `false` | 是否要求玩家必须接受资源包 |
| `prompt` | `NoteTone 音色资源包` | 资源包提示文字，留空则不显示 |
| `public-url` | 空 | 客户端使用的完整下载地址（http/https），最高优先覆盖 |
| `http-enabled` | `auto` | 是否启动内置 HTTP：`auto` / `true` / `false` |
| `bind-address` | `0.0.0.0` | 内置 HTTP 监听地址 |
| `port` | `8123` | 内置 HTTP 监听端口 |
| `path` | `/notetone/notetone-resourcepack.zip` | 内置 HTTP 接收请求的路径，与磁盘路径无关 |
| `advertised-host` | 空 | 自动生成下载地址时使用的主机名或 IP |

`http-enabled` 在 `auto` 模式下，仅当 `public-url` 留空且能确定主机（`advertised-host` 或服务端 `server-ip`）时才启动内置 HTTP；设为 `true` 可用于反向代理后端；设为 `false` 时不启动，需要自行托管资源包并填写 `public-url`。

不填 `public-url` 时，插件会自动生成地址 `http://<advertised-host 或 server-ip>:<实际端口><path>`；主机为空或为 `0.0.0.0` 等通配地址时无法生成。若填写的 `public-url` 格式无效，插件会停用内置 HTTP 并暂停下发，不会自动回退。

以下情况会下发资源包：

- 玩家进服时；
- 构建、重载或重建后，若资源包 SHA-1 或下载地址发生变化，向在线玩家重发；哈希与地址都未变时不重复发送。

以下情况不会下发：

- 没有可用的下载地址（`public-url` 无效/留空且无法自动生成）；
- 配置要求启动内置 HTTP 但绑定失败（如端口被占用），即使填写了 `public-url` 也会暂停下发。排除问题后执行 `/notetone reload` 重试；
- 没有任何可用的自定义采样。

下发时使用固定资源包 UUID，且不替换服务器或其他插件已下发的资源包，一个玩家可以同时加载多个资源包。使用 `/notetone info` 可查看当前下载地址与内置 HTTP 状态。

#### 直连内置 HTTP 示例

将以下内容替换到配置的 `resource-pack` 节，保留已有的 `instruments` 节：

```yml
resource-pack:
  public-url: ""
  http-enabled: auto
  bind-address: "0.0.0.0"
  port: 8123
  path: "/notetone/notetone-resourcepack.zip"
  advertised-host: "mc.example.com"
```

`public-url` 留空，`http-enabled: auto` 检测到可以确定主机，因此自动启动内置 HTTP。`advertised-host` 只用于自动拼接下载地址，最终下发的地址为 `http://mc.example.com:8123/notetone/notetone-resourcepack.zip`。玩家需能直接访问该端口。

#### 同机反向代理示例

```yml
resource-pack:
  public-url: "https://packs.example.com/notetone/pack.zip"
  http-enabled: true
  bind-address: "127.0.0.1"
  port: 8123
  path: "/notetone/pack.zip"
```

填写 `public-url` 后直接使用该地址，不再自动拼接，`advertised-host` 也不再参与；`http-enabled: true` 让内置 HTTP 在 `public-url` 非空时仍启动，作为反向代理后端。玩家访问 `https://packs.example.com/notetone/pack.zip`，代理应把请求转发到 `http://127.0.0.1:8123/notetone/pack.zip`。


## 管理员命令

所有命令都需要 notetone.admin 权限，默认授予 OP。

| 命令 | 用途 |
| --- | --- |
| `/notetone info` | 查看音色、资源包、SHA-1、内置 HTTP 状态和下载地址 |
| `/notetone list` | 查看每个音色的可用采样数、音量和映射方块 |
| `/notetone test <音色> <音高>` | 仅向执行命令的玩家播放采样，音高为 0 到 24 |
| `/notetone reload` | 重读配置，扫描采样，重建资源包并应用托管设置 |
| `/notetone pack build` | 按当前配置重新扫描采样并构建资源包，不重读配置文件 |

## License

Copyright (C) 2026 broken-dog

NoteTone is licensed under the GNU General Public License
version 3 only (GPL-3.0-only).

See [LICENSE](LICENSE) for details.
