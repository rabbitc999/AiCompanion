"""生成一批矢量头像（drawable XML），偏男性 / 偏女性 / 中性各若干。

为什么不下载图片：需要可商用授权，而且和现有插画风格对不齐。
程序化画的好处是——颜色、发型都由参数决定，能保证一整套视觉一致，
也不占多少 APK 体积（每个 <2KB）。

设计比例（96x96 画布，参考简约卡通头像的通用规范）：
- 头部占画面约 1/2：脸椭圆 rx=19 / ry=20（宽 38、高 40），中心 (48,32)
- 肩宽约为头宽的 1.5 倍：身体半圆宽 64
- 脖子短而连体：宽 14、露出约 6px，上压进脸、下接住身体，三段无缝
- 发型按脸的椭圆轮廓直接绘制：外轮廓在脸外侧（x≈26/70），内轮廓
  （发际线）压进脸里（y≈17），两侧沿脸颊下垂，保证头发贴着头而不是浮在头顶。
"""

import io
import os

OUT = r"app\src\main\res\drawable"

# 脸 / 脖子 / 身体基准
CX, CY = 48, 32
RX, RY = 19, 20
NECK_W = 14
NECK_TOP, NECK_BOTTOM = 44, 60
BODY_TOP = 58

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

# 脸：大椭圆
FACE = '''    <path
        android:fillColor="{skin}"
        android:pathData="M{cx},{cy}m-{rx},0a{rx},{ry} 0,1 1,{rx2},0a{rx},{ry} 0,1 1,-{rx2},0" />'''

# 脖子 + 身体
NECK_BODY = '''    <path
        android:fillColor="{skin}"
        android:pathData="M{nl},{ny}h{nw}v{nh}h-{nw}z" />
    <path
        android:fillColor="{shirt}"
        android:pathData="M16,96C16,74 30,58 48,58C66,58 80,74 80,96Z" />'''

# 发型：全部按新脸参数直接绘制（中心 48,32 / rx19 / ry20）。
# 每款都是「外轮廓沿脸外侧 + 内轮廓压进脸里」的环形，保证头发贴着头。
HAIR = {
    # 短发：帽形贴头顶，两侧到耳朵
    "short": '''    <path
        android:fillColor="{hair}"
        android:pathData="M48,8C36,8 26,18 26,33L33,33C33,24 39,18 48,18C57,18 63,24 63,33L70,33C70,18 60,8 48,8Z" />''',
    # 刺头：贴头帽形底 + 帽顶叠锯齿（两侧圆滑包脸，尖角不从两侧外突）
    "spiky": '''    <path
        android:fillColor="{hair}"
        android:pathData="M48,8C36,8 26,18 26,33L33,33C33,24 39,18 48,18C57,18 63,24 63,33L70,33C70,18 60,8 48,8Z" />
    <path
        android:fillColor="{hair}"
        android:pathData="M30,21L35,7L40,20Z" />
    <path
        android:fillColor="{hair}"
        android:pathData="M39,19L44,6L49,19Z" />
    <path
        android:fillColor="{hair}"
        android:pathData="M48,19L53,6L58,19Z" />
    <path
        android:fillColor="{hair}"
        android:pathData="M57,20L62,7L67,21Z" />''',
    # 寸头：薄薄一层贴头顶
    "buzz": '''    <path
        android:fillColor="{hair}"
        android:pathData="M48,11C38,11 29,19 29,30L34,30C34,23 40,18 48,18C56,18 62,23 62,30L67,30C67,19 58,11 48,11Z" />''',
    # 偏分：斜分 + 左侧一缕垂下
    "side": '''    <path
        android:fillColor="{hair}"
        android:pathData="M48,8C36,8 27,18 27,32L33,32C33,23 40,17 49,18C57,19 62,24 62,32L69,32C69,18 60,8 48,8Z" />
    <path
        android:fillColor="{hair}"
        android:pathData="M27,32L27,43L33,43L33,32Z" />''',
    # 长直发：两侧垂到肩，贴脸颊
    "long": '''    <path
        android:fillColor="{hair}"
        android:pathData="M48,7C35,7 26,17 26,32L26,56L33,56L33,30C33,21 39,16 48,16C57,16 63,21 63,30L63,56L70,56L70,32C70,17 61,7 48,7Z" />''',
    # 丸子头：贴头帽形（顶部压到 y=8 盖住头顶，不露头皮）+ 顶部发髻
    "bun": '''    <path
        android:fillColor="{hair}"
        android:pathData="M48,8C36,8 26,18 26,33L33,33C33,24 39,18 48,18C57,18 63,24 63,33L70,33C70,18 60,8 48,8Z" />
    <path
        android:fillColor="{hair}"
        android:pathData="M48,10m-8,0a8,8 0,1 1,16 0a8,8 0,1 1,-16 0" />''',
    # 马尾：贴头短发 + 右侧马尾
    "ponytail": '''    <path
        android:fillColor="{hair}"
        android:pathData="M48,8C36,8 26,18 26,32L33,32C33,24 39,18 48,18C57,18 63,24 63,32L70,32C70,18 60,8 48,8Z" />
    <path
        android:fillColor="{hair}"
        android:pathData="M65,19C76,23 79,38 75,52L68,50C71,38 69,28 63,24Z" />''',
    # 波波头：齐耳短发贴脸颊
    "bob": '''    <path
        android:fillColor="{hair}"
        android:pathData="M48,9C35,9 26,19 26,32L26,46L33,46L33,29C33,21 39,17 48,17C57,17 63,21 63,29L63,46L70,46L70,32C70,19 61,9 48,9Z" />''',
}

SHIRTS = {
    "#DCE9F7": "#8FB4D9", "#E8E3F5": "#A99BD1", "#DFF1E8": "#8CC6A6",
    "#F7E7DC": "#D9A98C", "#FBE4EE": "#E29BB8", "#E9E4FA": "#A99BD1",
    "#E3F3F7": "#8EC2D1", "#FDF0DC": "#E0BE8E", "#EDEDF2": "#A8A8B8",
    "#E6EEF6": "#8FA9C9",
}


def main():
    """按 AVATARS 定义逐个生成矢量头像 XML 并写入 drawable 目录。"""
    os.makedirs(OUT, exist_ok=True)
    nl = CX - NECK_W / 2
    ny = NECK_TOP
    nh = NECK_BOTTOM - NECK_TOP
    for name, bg, skin, hair, style in AVATARS:
        shirt = SHIRTS.get(bg, "#9AA5B1")
        face = FACE.format(skin=skin, cx=CX, cy=CY, rx=RX, ry=RY, rx2=2*RX)
        neck_body = NECK_BODY.format(skin=skin, shirt=shirt,
                                     nl=nl, ny=ny, nw=NECK_W, nh=nh)
        hair_xml = HAIR[style].format(hair=hair)
        body = face + "\n" + neck_body + "\n" + hair_xml
        xml = TEMPLATE.format(bg=bg, body=body)
        path = os.path.join(OUT, name + ".xml")
        io.open(path, "w", encoding="utf-8", newline="\n").write(xml)
        print("wrote", name, len(xml), "bytes")


if __name__ == "__main__":
    main()
