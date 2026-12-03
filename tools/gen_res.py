import os

BASE = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app", "src", "main", "res")

VEC = '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="24dp" android:height="24dp"\n    android:viewportWidth="24" android:viewportHeight="24"\n    android:tint="?attr/colorControlNormal">\n{paths}</vector>\n'

files = {}

files["drawable/ic_image.xml"] = VEC.format(paths=(
    '    <path android:fillColor="#FF000000"\n'
    '        android:pathData="M19,5v14H5V5h14m0,-2H5C3.9,3 3,3.9 3,5v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2z" />\n'
    '    <path android:fillColor="#FF000000"\n'
    '        android:pathData="M14.14,9.86l-3.32,4.06 -2.32,-2.8L5,17h14z" />\n'
))

files["drawable/ic_emoji.xml"] = VEC.format(paths=(
    '    <path android:fillColor="#FF000000"\n'
    '        android:pathData="M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8z" />\n'
    '    <path android:fillColor="#FF000000"\n'
    '        android:pathData="M8.5,10m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0" />\n'
    '    <path android:fillColor="#FF000000"\n'
    '        android:pathData="M15.5,10m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0" />\n'
    '    <path android:fillColor="#FF000000"\n'
    '        android:pathData="M12,17.5c2.33,0 4.31,-1.46 5.11,-3.5H6.89c0.8,2.04 2.78,3.5 5.11,3.5z" />\n'
))

files["drawable/ic_palette.xml"] = VEC.format(paths=(
    '    <path android:fillColor="#FF000000"\n'
    '        android:pathData="M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9c0.83,0 1.5,-0.67 1.5,-1.5 0,-0.39 -0.15,-0.74 -0.39,-1.01 -0.23,-0.26 -0.38,-0.61 -0.38,-0.99 0,-0.83 0.67,-1.5 1.5,-1.5H16c2.76,0 5,-2.24 5,-5 0,-4.42 -4.03,-8 -9,-8zM6.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S5.67,9 6.5,9 8,9.67 8,10.5 7.33,12 6.5,12zM9.5,8C8.67,8 8,7.33 8,6.5S8.67,5 9.5,5 11,5.67 11,6.5 10.33,8 9.5,8zM14.5,8c-0.83,0 -1.5,-0.67 -1.5,-1.5S13.67,5 14.5,5 16,5.67 16,6.5 15.33,8 14.5,8zM17.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S16.67,9 17.5,9 19,9.67 19,10.5 18.33,12 17.5,12z" />\n'
))

files["drawable/ic_search.xml"] = VEC.format(paths=(
    '    <path android:fillColor="#FF000000"\n'
    '        android:pathData="M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z" />\n'
))

files["drawable/ic_more.xml"] = VEC.format(paths=(
    '    <path android:fillColor="#FF000000" android:pathData="M12,6m-2,0a2,2 0,1 1,4 0a2,2 0,1 1,-4 0" />\n'
    '    <path android:fillColor="#FF000000" android:pathData="M12,12m-2,0a2,2 0,1 1,4 0a2,2 0,1 1,-4 0" />\n'
    '    <path android:fillColor="#FF000000" android:pathData="M12,18m-2,0a2,2 0,1 1,4 0a2,2 0,1 1,-4 0" />\n'
))

def gradient(start, end):
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<shape xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <gradient android:angle="270" android:startColor="%s" android:endColor="%s" />\n'
        '</shape>\n' % (start, end)
    )

files["drawable/bg_chat_1.xml"] = gradient("#EAF7FF", "#F7FBFF")
files["drawable/bg_chat_2.xml"] = gradient("#FFF1F6", "#FDF8F2")
files["drawable/bg_chat_3.xml"] = gradient("#EAF8EF", "#FAFDF5")
files["drawable/bg_chat_4.xml"] = gradient("#F2F0FF", "#FBF9FF")

bubble = (
    '<?xml version="1.0" encoding="utf-8"?>\n'
    '<shape xmlns:android="http://schemas.android.com/apk/res/android">\n'
    '    <solid android:color="%s" />\n'
    '    <corners android:radius="14dp" />\n'
    '</shape>\n'
)
files["drawable/bg_bubble_user.xml"] = bubble % "@color/qq_blue"
files["drawable/bg_bubble_ai.xml"] = bubble % "@color/qq_card"

for rel, content in files.items():
    path = os.path.join(BASE, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)
    print("wrote", rel)
