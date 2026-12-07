import subprocess
import time

adb = r"C:\Users\rabbitc\AppData\Local\Android\Sdk\platform-tools\adb.exe"
dev = "emulator-5554"
now = int(time.time() * 1000)
rows = [
    ("短", "这条引用内容比较长，用来测试引用块在窄气泡里是不是也能通栏显示"),
    ("这是一条比较长的回复内容，用来把气泡撑宽，看看引用块能不能跟着一起变宽。", "短引用"),
    ("中等长度的回复，看看引用块和气泡边界", "中等长度的引用内容，测试一下"),
    ("长" * 30, "短"),
    ("短回复", "长引用" * 12),
    ("再来一条长回复，把气泡撑到最大宽度，确认引用块右侧贴边。", "引用"),
]
for i, (content, quote) in enumerate(rows):
    sql = (
        "insert into messages (conversationId,role,content,attachmentIds,analyzed,favorite,"
        "createdAt,senderId,senderName,mentions,turnIndex,relationDelta,moodHint,"
        "quoteId,quoteSender,quoteTime,quoteContent) values "
        f"(1,'user','{content}','',1,0,{now + i},0,'我','',{100 + i},0,'',1,'小糖果',{now - 60000},'{quote}')"
    )
    p = subprocess.run(
        [adb, "-s", dev, "shell", f'run-as com.rabbitc.aicompanion sqlite3 databases/ai_companion.db "{sql}"'],
        capture_output=True,
        text=True,
    )
    print(i, p.returncode, p.stderr.strip())
