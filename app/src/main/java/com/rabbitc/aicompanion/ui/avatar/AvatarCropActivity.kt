package com.rabbitc.aicompanion.ui.avatar

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.os.BundleCompat
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityAvatarCropBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 头像裁剪页：从相册选完图后先到这里，确认才算真正上传。
 *
 * 页面只做两件事——把[源图]交给 [AvatarCropView] 让人拖/缩，确认时导出 256px 方图写到私有目录，
 * 再把路径回传给调用方。落库仍由 AvatarLoader / UserAvatarStore 负责，裁剪页不认识角色或用户。
 */
class AvatarCropActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAvatarCropBinding
    private var busy = false

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityAvatarCropBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        val uri = intent.extras?.let { BundleCompat.getParcelable(it, EXTRA_IMAGE_URI, Uri::class.java) }
        if (uri == null) {
            Toast.makeText(this, "没有拿到这张图片，请重新选择", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnReset.setOnClickListener { binding.cropView.reset() }
        binding.btnRepick.setOnClickListener { setResult(RESULT_REPICK); finish() }
        binding.btnDone.setOnClickListener { done() }
        binding.btnDoneHead.setOnClickListener { done() }
        binding.cropView.onCropChanged = { bitmap -> binding.preview.setImageBitmap(bitmap) }

        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { decode(uri) }
            if (bitmap == null) {
                Toast.makeText(this@AvatarCropActivity, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                binding.cropView.setSource(bitmap)
            }
        }
    }

    /** 先读尺寸按需降采样：相册里动辄几千像素，原图解码进内存没必要。 */
    private fun decode(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        // 任一边过长就再降一档：长图按 && 会整张原图解码进内存，没必要
        while (w / 2 >= MAX_SIDE || h / 2 >= MAX_SIDE) {
            w /= 2
            h /= 2
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    /** 导出方图到私有目录并返回路径；写盘在 IO 线程，避免拖慢确认按钮。 */
    private fun done() {
        if (busy) return
        val bitmap = binding.cropView.crop() ?: return
        busy = true
        binding.btnDone.isEnabled = false
        binding.btnDoneHead.isEnabled = false
        lifecycleScope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(filesDir, "avatars").apply { mkdirs() }
                    val dest = File(dir, "crop_${System.currentTimeMillis()}.png")
                    FileOutputStream(dest).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    dest.absolutePath
                }.getOrNull()
            }
            if (path == null) {
                Toast.makeText(this@AvatarCropActivity, "保存失败，请重试", Toast.LENGTH_SHORT).show()
                busy = false
                binding.btnDone.isEnabled = true
                binding.btnDoneHead.isEnabled = true
                return@launch
            }
            setResult(RESULT_OK, Intent().putExtra(EXTRA_CROP_PATH, path))
            finish()
        }
    }

    companion object {
        private const val EXTRA_IMAGE_URI = "image_uri"
        private const val EXTRA_CROP_PATH = "crop_path"
        private const val MAX_SIDE = 2048

        /** 用户不想裁这张，回调用方的相册选择再选一次。 */
        const val RESULT_REPICK = RESULT_FIRST_USER + 1

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param uri 资源 URI
         * @return Intent 类型结果
         */
        fun intent(context: Context, uri: Uri): Intent =
            Intent(context, AvatarCropActivity::class.java).putExtra(EXTRA_IMAGE_URI, uri)

        /** 从确认结果里取裁剪后的方图路径。 */
        fun cropPathFrom(data: Intent?): String? = data?.getStringExtra(EXTRA_CROP_PATH)
    }
}
