"""生成一批矢量头像（drawable XML），偏男性 / 偏女性 / 中性各若干。

为什么不下载图片：需要可商用授权，而且和现有插画风格对不齐。
程序化画的好处是——颜色、发型、配饰都由参数决定，能保证一整套视觉一致，
也不占多少 APK 体积（每个 <2KB）。

设计：圆形底 + 简笔人像（头、发、颈、肩），靠
- 底色（冷暖）
- 发型（短发/刺头/寸头/长发/丸子头/马尾）
- 配饰（眼镜、领巾）
拉开差异。
"""

import io
import os

OUT = r"app\src\main\res\drawable"

# 头像定义：id, 底色, 皮肤, 头发色, 发型
AVATARS = [
    # ---- 偏男性 ----
    ("avatar_m1", "#DCE9F7", "#F2C9A0", "#2F3542", "short"),      # 短发清爽
    ("avatar_m2", "#E8E3F5", "#E8B88A", "#1F232B", "spiky"),      # 刺头
    ("avatar_m3", "#DFF1E8", "#F2C9A0", "#4A3B2A", "buzz"),       # 寸头
    ("avatar_m4", "#F7E7DC", "#D9A273", "#14181F", "side"),       # 偏分
    # ---- 偏女性 ----
    ("avatar_f1", "#FBE4EE", "#F5CDB4", "#3A2A2A", "long"),       # 长直发
    ("avatar_f2", "#E9E4FA", "#F0C3A4", "#5C3A2E", "bun"),        # 丸子头
    ("avatar_f3", "#E3F3F7", "#F7D2B8", "#2E2A33", "ponytail"),   # 马尾
    ("avatar_f4", "#FDF0DC", "#E8B996", "#6B4630", "bob"),        # 波波头
    # ---- 中性 ----
    ("avatar_n1", "#EDEDF2", "#E0BC9E", "#383838", "short"),
    ("avatar_n2", "#E6EEF6", "#F0C8AC", "#503A45", "bob"),
]

TEMPLATE = '''<?xml version="1.0" encoding="utf-8"?>
<!-- 头像预设（程序化生成，见 tools/gen_avatars.py）。 -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="96dp"
    android:height="96dp"
    android:viewportWidth="96"
    android:viewportHeight="96">

    <path
        android:fillColor="{bg}"
        android:pathData="M48,0A48,48 0,1 1,48 96A48,48 0,1 1,48 0Z" />
{body}
</vector>
'''

# 头部与肩部（所有头像共用，靠颜色区分）
BASE = '''    <path
        android:fillColor="{skin}"
        android:pathData="M48,20m-15,0a15,17 0,1 1,30 0a15,17 0,1 1,-30 0" />
    <path
        android:fillColor="{skin}"
        android:pathData="M44,50h8v10h-8z" />
    <path
        android:fillColor="{shirt}"
        android:pathData="M20,96C20,76 31,64 48,64C65,64 76,76 76,96Z" />'''

HAIR = {
    # 短发：盖住头顶一圈
    "short": '''    <path
        android:fillColor="{hair}"
        android:pathData="M33,20C33,10 39,4 48,4C57,4 63,10 63,20C63,16 58,12 48,12C38,12 33,16 33,20Z" />''',
    # 刺头：头顶锯齿
    "spiky": '''    <path
        android:fillColor="{hair}"
        android:pathData="M33,22L36,8L41,15L45,4L49,14L54,6L58,16L63,10L63,22C58,15 38,15 33,22Z" />''',
    # 寸头：薄薄一层
    "buzz": '''    <path
        android:fillColor="{hair}"
        android:pathData="M34,19C34,12 40,6 48,6C56,6 62,12 62,19C60,14 55,11 48,11C41,11 36,14 34,19Z" />''',
    # 偏分
    "side": '''    <path
        android:fillColor="{hair}"
        android:pathData="M32,21C32,10 40,3 49,3C58,3 65,9 65,20C63,13 56,9 48,10C41,11 35,15 32,21Z" />
    <path
        android:fillColor="{hair}"
        android:pathData="M32,21C32,26 33,30 34,33L36,33C35,29 35,24 35,21Z" />''',
    # 长直发：两侧垂下来
    "long": '''    <path
        android:fillColor="{hair}"
        android:pathData="M31,24C31,10 39,3 48,3C57,3 65,10 65,24L65,60L59,60L59,30C58,18 54,13 48,13C42,13 38,18 37,30L37,60L31,60Z" />''',
    # 丸子头
    "bun": '''    <path
        android:fillColor="{hair}"
        android:pathData="M48,2m-9,0a9,9 0,1 1,18 0a9,9 0,1 1,-18 0" />
    <path
        android:fillColor="{hair}"
        android:pathData="M33,22C33,12 39,7 48,7C57,7 63,12 63,22C61,15 55,12 48,12C41,12 35,15 33,22Z" />''',
    # 马尾
    "ponytail": '''    <path
        android:fillColor="{hair}"
        android:pathData="M33,22C33,11 39,5 48,5C57,5 63,11 63,22C61,14 55,11 48,11C41,11 35,14 33,22Z" />
    <path
        android:fillColor="{hair}"
        android:pathData="M62,20C70,24 73,36 70,52L64,50C67,36 65,27 60,24Z" />''',
    # 波波头
    "bob": '''    <path
        android:fillColor="{hair}"
        android:pathData="M31,26C31,11 39,4 48,4C57,4 65,11 65,26L65,42L59,42L59,28C58,17 54,13 48,13C42,13 38,17 37,28L37,42L31,42Z" />''',
}

SHIRTS = {
    "#DCE9F7": "#8FB4D9", "#E8E3F5": "#A99BD1", "#DFF1E8": "#8CC6A6",
    "#F7E7DC": "#D9A98C", "#FBE4EE": "#E29BB8", "#E9E4FA": "#A99BD1",
    "#E3F3F7": "#8EC2D1", "#FDF0DC": "#E0BE8E", "#EDEDF2": "#A8A8B8",
    "#E6EEF6": "#8FA9C9",
}


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, bg, skin, hair, style in AVATARS:
        shirt = SHIRTS.get(bg, "#9AA5B1")
        body = BASE.format(skin=skin, shirt=shirt)
        body += "\n" + HAIR[style].format(hair=hair)
        xml = TEMPLATE.format(bg=bg, body=body)
        path = os.path.join(OUT, name + ".xml")
        io.open(path, "w", encoding="utf-8", newline="\n").write(xml)
        print("wrote", name, len(xml), "bytes")


if __name__ == "__main__":
    main()
