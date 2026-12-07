from PIL import Image

src = r"C:\Users\rabbitc\.dsh\attachments\v1\objects\43\43cd75d8213ec92907282680a7f53d2d41a5d37117d22c4d24d7619f5b683e39"
im = Image.open(src).convert("RGB")
print(im.size)
# 引用气泡（糖糖 22:31）大致位置，裁大一点再放大
box = (180, 1740, 1140, 2110)
crop = im.crop(box)
crop = crop.resize((crop.width * 2, crop.height * 2), Image.LANCZOS)
crop.save(".tmp_quote_corner.png")
print("saved", crop.size)
