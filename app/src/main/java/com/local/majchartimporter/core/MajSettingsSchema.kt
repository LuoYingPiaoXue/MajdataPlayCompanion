package com.local.majchartimporter.core

data class FieldMeta(
    val label: String,
    val description: String? = null,
    val enumOptions: List<String>? = null,
    val minNumber: Double? = null,
    val maxNumber: Double? = null,
    val isSkinField: Boolean = false
)

/**
 * Known Chinese metadata, enum values, and section ordering derived directly from
 * TeamMajdata/MajdataPlay source definitions. Unknown keys are still displayed dynamically.
 */
object MajSettingsSchema {
    val USER_SECTION_ORDER = listOf("Display", "Game", "Judge", "Volume", "Touch")
    val SYSTEM_SECTION_ORDER = listOf("Common", "Rendering", "Audio", "Network", "Decoding", "Encoding", "Debug", "IO")

    private val BG_INFO_OPTIONS = listOf(
        "CPCombo", "PCombo", "Combo",
        "Achievement_101", "Achievement_100", "Achievement",
        "AchievementClassical", "AchievementClassical_100",
        "DXScore", "DXScoreRank",
        "S_Border", "SS_Border", "SSS_Border",
        "MyBest", "Diff", "None"
    )

    private val JUDGE_DISPLAY_OPTIONS = listOf(
        "All", "BelowCP", "BelowP", "BelowGR", "MissOnly", "Disable"
    )

    private val ENFORCE_FAILURE_OPTIONS = listOf(
        "Disabled",
        "TrackSkip_S", "Retry_S",
        "TrackSkip_SS", "Retry_SS",
        "TrackSkip_SSS", "Retry_SSS",
        "TrackSkip_SSSPlus", "Retry_SSSPlus",
        "TrackSkip_Best", "Retry_Best",
        "TrackSkip_FC", "Retry_FC",
        "TrackSkip_AP", "Retry_AP"
    )

    private val SUBSCREEN_CLICK_OPTIONS = listOf(
        "None",
        "TrackSkip", "TrackSkip_1_Sec_Delay",
        "FastRetry", "FastRetry_1_Sec_Delay"
    )

    private val SECTION_LABELS = mapOf(
        "Display" to "显示 (Display)",
        "Game" to "游玩 (Game)",
        "Judge" to "判定 (Judge)",
        "Volume" to "音量 (Volume)",
        "Touch" to "触摸 (Touch)",
        "Common" to "通用 (Common)",
        "Rendering" to "渲染 (Rendering)",
        "Audio" to "音频 (Audio)",
        "Network" to "网络 (Network)",
        "Online" to "在线服务 (Online)",
        "Proxy" to "代理 (Proxy)",
        "Decoding" to "视频解码 (Decoding)",
        "Encoding" to "视频编码 (Encoding)",
        "Debug" to "调试 (Debug)",
        "IO" to "输入输出 (IO)"
    )

    private val FIELDS: Map<String, FieldMeta> = mapOf(
        // Display
        "Display.Language" to FieldMeta("界面语言", "留空表示跟随默认"),
        "Display.Skin" to FieldMeta("皮肤", "从 Skins/ 文件夹中选择", isSkinField = true),
        "Display.BGInfo" to FieldMeta("主屏中央信息", enumOptions = BG_INFO_OPTIONS),
        "Display.SecondaryBGInfo" to FieldMeta("主屏次要信息", enumOptions = BG_INFO_OPTIONS),
        "Display.SubScreenBGInfo" to FieldMeta("副屏中央信息", enumOptions = BG_INFO_OPTIONS),
        "Display.TopInfo" to FieldMeta("顶部信息显示", enumOptions = listOf("None", "Judge", "Timing")),
        "Display.TapScale" to FieldMeta("Tap 缩放", minNumber = 0.0, maxNumber = 2.0),
        "Display.HoldScale" to FieldMeta("Hold 缩放", minNumber = 0.0, maxNumber = 2.0),
        "Display.TouchScale" to FieldMeta("Touch 缩放", minNumber = 0.0, maxNumber = 2.0),
        "Display.SlideScale" to FieldMeta("Slide 缩放", minNumber = 0.0, maxNumber = 2.0),
        "Display.SlidePathStyle" to FieldMeta("Slide 衔接样式", enumOptions = listOf("Classic", "Medium", "Perfect")),
        "Display.TouchFeedback" to FieldMeta("触摸反馈显示", enumOptions = listOf("All", "Outer_Only", "Inner_Only", "Disable")),
        "Display.DisplaySensor" to FieldMeta("显示判定区调试框"),
        "Display.SensorPosition" to FieldMeta("判定区调试位置", enumOptions = listOf("MainScreen", "SubScreen")),
        "Display.SensorStyle" to FieldMeta("判定区调试样式", enumOptions = listOf("Brightness", "RedGreen", "Classic")),
        "Display.SensorOpacity" to FieldMeta("判定区调试不透明度", minNumber = 10.0, maxNumber = 90.0),
        "Display.TouchRadiusDisplay" to FieldMeta("触摸半径调试覆盖", enumOptions = listOf("Disable", "Base", "All")),

        // Game
        "Game.TapSpeed" to FieldMeta("Tap 流速"),
        "Game.TouchSpeed" to FieldMeta("Touch 流速"),
        "Game.SlideFadeInOffset" to FieldMeta("Slide 淡入偏移"),
        "Game.BackgroundDim" to FieldMeta("背景暗度", "0 为最亮，1 为全黑", minNumber = 0.0, maxNumber = 1.0),
        "Game.SkipVideoDownload" to FieldMeta("在线游玩跳过视频下载"),
        "Game.StarRotation" to FieldMeta("星星旋转动画"),
        "Game.TrackSkip" to FieldMeta("启用跳过乐曲", "按住 2/3/6/7 触发"),
        "Game.EnforceGameFailure" to FieldMeta("强制判定失败条件", enumOptions = ENFORCE_FAILURE_OPTIONS),
        "Game.FastRetry" to FieldMeta("启用快速重开", "按住 3/4/5/6 触发"),
        "Game.FastPractice" to FieldMeta("启用快速练习", "按住 1/2/7/8 触发"),
        "Game.GameplaySubScreenClickBehavior" to FieldMeta("游玩时副屏点击行为", enumOptions = SUBSCREEN_CLICK_OPTIONS),
        "Game.Mirror" to FieldMeta("镜像模式", enumOptions = listOf("Off", "LRMirror", "UDMirror")),
        "Game.Rotation" to FieldMeta("键位旋转 (-7~7)", minNumber = -7.0, maxNumber = 7.0),
        "Game.SlideSkipping" to FieldMeta("允许 Slide 跳帧判定"),
        "Game.Random" to FieldMeta("随机模式", enumOptions = listOf("Disabled", "RANDOM", "S_RANDOM")),
        "Game.ButtonRingForTouch" to FieldMeta("使用外键替代 Touch"),
        "Game.LeadInTime" to FieldMeta("开场前奏等待", minNumber = 1.0, maxNumber = 5.0),
        "Game.ManualStartGame" to FieldMeta("手动开始游戏"),
        "Game.NoteAppearRate" to FieldMeta("音符出现率"),

        // Judge
        "Judge.AudioOffset" to FieldMeta("音频偏移"),
        "Judge.JudgeOffset" to FieldMeta("判定偏移"),
        "Judge.AnswerOffset" to FieldMeta("正解音偏移"),
        "Judge.TouchPanelOffset" to FieldMeta("触摸板偏移"),
        "Judge.EnableJudgeTimingGauge" to FieldMeta("显示判定时序条"),
        "Judge.AutoAdjustAudioOffset" to FieldMeta("自动调整音频偏移"),
        "Judge.OffsetUnit" to FieldMeta("偏移单位", enumOptions = listOf("Second", "Frame")),
        "Judge.Mode" to FieldMeta("判定模式", enumOptions = listOf("Classic", "Modern")),
        "Judge.DisplayCriticalPerfect" to FieldMeta("显示绝赞 (Critical Perfect)"),
        "Judge.DisplayBreakScore" to FieldMeta("显示 Break 分数"),
        "Judge.FastLateType" to FieldMeta("Fast/Late 显示", enumOptions = JUDGE_DISPLAY_OPTIONS),
        "Judge.NoteJudgeType" to FieldMeta("Tap/Hold 判定显示", enumOptions = JUDGE_DISPLAY_OPTIONS),
        "Judge.TouchJudgeType" to FieldMeta("Touch 判定显示", enumOptions = JUDGE_DISPLAY_OPTIONS),
        "Judge.SlideJudgeType" to FieldMeta("Slide 判定显示", enumOptions = JUDGE_DISPLAY_OPTIONS),
        "Judge.BreakJudgeType" to FieldMeta("Break 判定显示", enumOptions = JUDGE_DISPLAY_OPTIONS),
        "Judge.BreakFastLateType" to FieldMeta("Break Fast/Late 显示", enumOptions = JUDGE_DISPLAY_OPTIONS),
        "Judge.SlideSortOrder" to FieldMeta("Slide 判定排序", enumOptions = listOf("Classic", "Modern")),
        "Judge.OuterJudgeDistance" to FieldMeta("外圈判定距离", minNumber = 0.0, maxNumber = 1.0),
        "Judge.InnerJudgeDistance" to FieldMeta("内圈判定距离", minNumber = 0.0, maxNumber = 1.0),
        "Judge.DisplayHoldHeadJudgeResult" to FieldMeta("显示 Hold 头部判定结果"),

        // Volume
        "Volume.Global" to FieldMeta("主音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.BGM" to FieldMeta("BGM 音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.Track" to FieldMeta("歌曲音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.Answer" to FieldMeta("正解音音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.Tap" to FieldMeta("Tap 音效音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.Ex" to FieldMeta("Ex 音效音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.Break" to FieldMeta("Break 音效音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.Slide" to FieldMeta("Slide 音效音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.Touch" to FieldMeta("Touch 音效音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.Hanabi" to FieldMeta("烟花音效音量", minNumber = 0.0, maxNumber = 2.0),
        "Volume.Voice" to FieldMeta("语音音量", minNumber = 0.0, maxNumber = 2.0),

        // Touch
        "Touch.TouchSimulationRadius" to FieldMeta("模拟触摸半径", minNumber = 0.0, maxNumber = 2.0),
        "Touch.TouchAAreaExtraRadius" to FieldMeta("A 区额外半径", minNumber = 0.0, maxNumber = 2.0),
        "Touch.TouchBAreaExtraRadius" to FieldMeta("B 区额外半径", minNumber = 0.0, maxNumber = 2.0),
        "Touch.TouchCAreaExtraRadius" to FieldMeta("C 区额外半径", minNumber = 0.0, maxNumber = 2.0),
        "Touch.TouchDAreaExtraRadius" to FieldMeta("D 区额外半径", minNumber = 0.0, maxNumber = 2.0),
        "Touch.TouchEAreaExtraRadius" to FieldMeta("E 区额外半径", minNumber = 0.0, maxNumber = 2.0),
        "Touch.TouchRadiusAdjust" to FieldMeta("整体触摸半径调整", minNumber = 0.0, maxNumber = 2.0),

        // System: Common
        "Common.RecordMode" to FieldMeta("录制模式", enumOptions = listOf("Disable", "OBSTrigger", "FFmpeg")),
        "Common.MenuOptionIterationSpeed" to FieldMeta("设置菜单翻页速度"),
        "Common.HideCursorInGame" to FieldMeta("游玩时隐藏光标"),
        "Common.NoteFolding" to FieldMeta("音符折叠优化"),
        "Common.DJAutoPolicy" to FieldMeta("DJAuto 策略", enumOptions = listOf("Strict", "Permissive")),

        // System: Rendering
        "Rendering.RenderQuality" to FieldMeta(
            "渲染画质预设",
            enumOptions = listOf("EnergySaving", "Performance", "Beautiful", "Refined", "Custom")
        ),
        "Rendering.FPSLimit" to FieldMeta("帧率上限", "-1 表示不限制"),
        "Rendering.VSync" to FieldMeta("垂直同步 (VSync)"),
        "Rendering.AntiAliasing" to FieldMeta("抗锯齿", enumOptions = listOf("Disabled", "MSAA2x", "MSAA4x", "MSAA8x")),
        "Rendering.TextureQuality" to FieldMeta("纹理质量", enumOptions = listOf("Low", "Medium", "High")),
        "Rendering.UIOutlineMode" to FieldMeta(
            "UI 描边与模糊模式",
            enumOptions = listOf("None", "Performance", "All", "GaussianBlur", "LiquidGlass")
        ),
        "Rendering.UIBackdropStyle" to FieldMeta("Refined 背景效果", enumOptions = listOf("GaussianBlur", "LiquidGlass")),
        "Rendering.OutputMode" to FieldMeta("渲染输出模式", enumOptions = listOf("Direct", "Intermediate")),
        "Rendering.CompatibilityMode" to FieldMeta("兼容模式"),
        "Rendering.SystemResolutionScaling" to FieldMeta("系统分辨率缩放 (%)", minNumber = 10.0, maxNumber = 100.0),
        "Rendering.RenderScale" to FieldMeta("渲染缩放 (%)", minNumber = 10.0, maxNumber = 200.0),

        // System: Audio
        "Audio.ForceMono" to FieldMeta("强制单声道"),
        "Audio.Backend" to FieldMeta("音频后端", enumOptions = listOf("Unity", "Wasapi", "Asio", "BassSimple")),

        // System: Network
        "Network.Online.Enable" to FieldMeta("启用在线功能"),
        "Network.Proxy.Enable" to FieldMeta("启用代理"),
        "Network.Proxy.Url" to FieldMeta("代理地址")
    )

    fun sectionLabel(sectionKey: String): String = SECTION_LABELS[sectionKey] ?: sectionKey

    fun fieldMeta(dotPath: String): FieldMeta? = FIELDS[dotPath]
}
