<details>
<summary>中文</summary>

# Simple Veinminer

连锁采集方块，支持默认、区域，直线和连锁去皮，四种模式切换，全局配置界面可调。

### 功能

- 按住 `~`（可在“控制”界面改键）时连锁挖掘方块；
- 按住 `~` 滚动鼠标滚轮切换挖掘模式：
  - **默认**：挖掘与准星方块相连的同种方块；
  - **区域**：挖掘与准星所指的面平行的一层方块，大小可在配置界面选择 3x3、5x5、9x9；
  - **直线**：沿准星所指的面向内挖一条直线，N 随“最多连锁方块数量”变化；
- 区域和直线模式会挖掉范围内的所有方块，挖掘方向跟随准星所指的面；
- 按住 `~` 用斧头右击原木时，可连锁去除相连同种方块的外皮；
- 瞄准时在准星下方显示“可挖掘x个方块”，并为即将被挖掉的方块绘制外轮廓描边；
- 客户端指令 `/veinminer`（或 `/veinminer config`）打开配置界面；安装 Mod Menu 后也可以直接从模组列表打开；可修改：
  - 最多连锁方块数量（含手动挖掉的 1 个）；
  - 区域模式大小（3x3 / 5x5 / 9x9）；
  - 是否合并方块与经验掉落；
  - 是否显示方块描边；
  - 是否开启树叶快速腐烂（默认关闭）；
  - 是否开启斧头连锁去皮（默认关闭）；
  - 连锁成熟农作物并种植（开发中，按钮暂不可用）。

配置保存在全局的 `config/simple-veinminer.json`，对所有存档统一生效。

</details>

# Simple Veinminer

A vein-mining mod that supports four modes: Default, Area, linear, and dehulled. It comes with a global configuration screen for adjustments.

## Features

- Hold `~` (rebindable in the Controls menu) to vein-mine blocks.
- While holding `~`, scroll the mouse wheel to switch mining modes:
  - **Default**: Mine all connected blocks of the same type as the block you are aiming at.
  - **Area**: Mine a layer of blocks parallel to the face you are targeting. The size can be set in the config to 3×3, 5×5, or 9×9.
  - **Line**: Dig a straight line inward along the targeted face. The length scales with the "Maximum vein size" setting.
- Area and Line modes break every block within the selected range; the mining direction follows the block face your crosshair points at.
- While holding `~`, right-click logs with an axe to strip the bark of all connected matching logs.
- A hint reading "Can mine x blocks" appears below your crosshair when aiming, and an outline is drawn around blocks that will be mined.
- Client-side command `/veinminer` (or `/veinminer config`) opens the configuration screen. If Mod Menu is installed, you can also open it directly from the mod list. Configurable options:
  - Maximum vein size (including the block you break manually).
  - Area mode size (3×3 / 5×5 / 9×9).
  - Whether to merge block and experience drops.
  - Whether to render block outlines.
  - Whether to enable fast leaf decay (off by default).
  - Whether to enable axe strip vein-mining (off by default).
  - Chain-harvest mature crops and replant (WIP; the button is currently disabled).

Settings are saved globally in `config/simple-veinminer.json` and apply to all worlds.