package com.rimvydop.redboxpcemulator

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * Creates an independent, sparse-preserving copy of a VM's primary disk.
 *
 * It deliberately refuses unsafe fallbacks that could expand a sparse 32-128 GB
 * virtual disk into a full-size physical copy without enough free storage.
 */
internal object VmDiskCloner {
    data class Result(val file: File, val logicalBytes: Long, val copiedBytes: Long)

    // Linux/Bionic lseek() values. The framework exposes Os.lseek() but not these
    // GNU extension constants on every Android SDK level.
    private const val SEEK_DATA = 3
    private const val SEEK_HOLE = 4
    private const val SAFETY_MARGIN_BYTES = 64L * 1024L * 1024L
    private const val COPY_BUFFER_BYTES = 1024 * 1024

    fun clonePrimaryDisk(
        context: Context,
        sourcePath: String,
        destinationVmName: String,
        sourceFileName: String = File(sourcePath).name,
        onProgress: (Int) -> Unit = {}
    ): Result {
        require(sourcePath.isNotBlank()) { "Máy nguồn chưa có ổ đĩa hệ thống để nhân bản." }

        val sourcePfd = openSource(context, sourcePath)
        var duplicateFd: java.io.FileDescriptor? = null
        var destination: File? = null
        try {
            val sourceStat = Os.fstat(sourcePfd.fileDescriptor)
            val logicalBytes = sourceStat.st_size
            require(logicalBytes > 0L) { "Ổ đĩa nguồn rỗng hoặc không đọc được." }
            val allocatedBytes = (sourceStat.st_blocks * 512L).coerceAtLeast(1L)

            val root = File(context.filesDir, "vm-disks").canonicalFile
            if (!root.exists() && !root.mkdirs()) throw IOException("Không thể tạo kho ổ đĩa ORVEXA.")
            val folder = File(root, "clone-${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}")
            if (!folder.mkdirs()) throw IOException("Không thể tạo vùng dữ liệu riêng cho máy nhân bản.")
            val safeName = destinationVmName.trim()
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('_')
                .ifBlank { "OrvexaClone" }
            val sourceExtension = File(sourceFileName).extension.lowercase()
            val diskExtension = sourceExtension.takeIf {
                it in setOf("img", "raw", "qcow", "qcow2", "vdi", "vhd", "vpc")
            } ?: "img"
            val destinationFile = File(folder, "$safeName.$diskExtension")
            destination = destinationFile

            val freeBytes = StatFs(root.absolutePath).availableBytes
            val requiredByAllocation = allocatedBytes + SAFETY_MARGIN_BYTES
            if (freeBytes < requiredByAllocation) {
                throw IOException(
                    "Không đủ dung lượng để nhân bản ổ đĩa. Cần khoảng " +
                        "${requiredByAllocation / (1024L * 1024L)} MB trống."
                )
            }

            val readFileDescriptor = Os.dup(sourcePfd.fileDescriptor)
            duplicateFd = readFileDescriptor
            val sourceInput = FileInputStream(readFileDescriptor)
            // FileInputStream now owns the duplicated descriptor and closes it in use{}.
            // Clear the fallback handle to prevent a second close of a potentially reused FD.
            duplicateFd = null
            sourceInput.channel.use { input ->
                RandomAccessFile(destinationFile, "rw").use { outputFile ->
                    outputFile.setLength(logicalBytes)
                    val output = outputFile.channel
                    val expectedProgressBytes = allocatedBytes.coerceAtMost(logicalBytes)
                    var copiedBytes = 0L
                    var cursor = 0L
                    var sparseSeekSupported = true

                    while (cursor < logicalBytes) {
                        val dataStart = try {
                            Os.lseek(readFileDescriptor, cursor, SEEK_DATA)
                        } catch (error: ErrnoException) {
                            if (error.errno == OsConstants.ENXIO) break
                            if (error.errno == OsConstants.EINVAL || error.errno == OsConstants.ENOSYS) {
                                sparseSeekSupported = false
                                break
                            }
                            throw IOException("Không thể đọc vùng dữ liệu của ổ đĩa nguồn.", error)
                        }

                        val dataEnd = try {
                            Os.lseek(readFileDescriptor, dataStart, SEEK_HOLE).coerceAtMost(logicalBytes)
                        } catch (error: ErrnoException) {
                            if (error.errno == OsConstants.EINVAL || error.errno == OsConstants.ENOSYS) {
                                sparseSeekSupported = false
                                break
                            }
                            throw IOException("Không thể xác định vùng trống của ổ đĩa nguồn.", error)
                        }

                        if (dataStart < cursor || dataEnd <= dataStart) {
                            throw IOException("Filesystem trả về vùng ổ đĩa không hợp lệ; đã dừng để bảo vệ dữ liệu.")
                        }

                        val extentBytes = dataEnd - dataStart
                        if (freeBytes < extentBytes + SAFETY_MARGIN_BYTES && copiedBytes == 0L) {
                            throw IOException(
                                "Bộ nhớ không đủ để sao chép vùng dữ liệu của ổ đĩa. " +
                                    "ORVEXA chưa thay đổi máy nguồn."
                            )
                        }
                        output.position(dataStart)
                        copiedBytes += copyRange(input, output, dataStart, extentBytes, logicalBytes, copiedBytes, expectedProgressBytes, onProgress)
                        cursor = dataEnd
                    }

                    if (!sparseSeekSupported) {
                        // Do not silently materialize a sparse image into a huge full-size file.
                        if (freeBytes < logicalBytes + SAFETY_MARGIN_BYTES) {
                            throw IOException(
                                "Bộ nhớ hiện tại không hỗ trợ sao chép ổ đĩa thưa an toàn. " +
                                    "Cần ít nhất ${(logicalBytes + SAFETY_MARGIN_BYTES) / (1024L * 1024L)} MB trống."
                            )
                        }
                        output.truncate(0L)
                        outputFile.setLength(logicalBytes)
                        val copied = copyRange(input, output, 0L, logicalBytes, logicalBytes, 0L, logicalBytes, onProgress)
                        copiedBytes = copied
                    }

                    output.force(true)
                    outputFile.fd.sync()
                    if (destinationFile.length() != logicalBytes) {
                        throw IOException("Ổ đĩa nhân bản không đủ kích thước; bản sao đã bị loại bỏ.")
                    }
                    onProgress(100)
                    return Result(destinationFile, logicalBytes, copiedBytes)
                }
            }
        } catch (error: Exception) {
            destination?.parentFile?.deleteRecursively()
            throw error
        } finally {
            try { duplicateFd?.let { Os.close(it) } } catch (_: Exception) {}
            try { sourcePfd.close() } catch (_: Exception) {}
        }
    }

    private fun openSource(context: Context, sourcePath: String): ParcelFileDescriptor {
        val uri = runCatching { Uri.parse(sourcePath) }.getOrNull()
        return when {
            uri?.scheme.equals("content", ignoreCase = true) -> {
                context.contentResolver.openFileDescriptor(uri!!, "r")
                    ?: throw IOException("Không thể mở ổ đĩa nguồn đã chọn.")
            }
            uri?.scheme.equals("file", ignoreCase = true) -> {
                val file = File(uri!!.path ?: throw IOException("Đường dẫn ổ đĩa không hợp lệ."))
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            else -> {
                val file = File(sourcePath)
                if (!file.isFile) throw IOException("Không tìm thấy file ổ đĩa nguồn.")
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
    }

    private fun copyRange(
        input: FileChannel,
        output: FileChannel,
        sourceOffset: Long,
        byteCount: Long,
        logicalBytes: Long,
        alreadyCopied: Long,
        progressDenominator: Long,
        onProgress: (Int) -> Unit
    ): Long {
        var position = sourceOffset
        val end = sourceOffset + byteCount
        var copied = alreadyCopied
        val fallback = ByteBuffer.allocateDirect(COPY_BUFFER_BYTES)
        while (position < end) {
            val moved = input.transferTo(position, end - position, output)
            if (moved > 0L) {
                position += moved
                copied += moved
            } else {
                fallback.clear()
                fallback.limit(min(fallback.capacity().toLong(), end - position).toInt())
                val read = input.read(fallback, position)
                if (read <= 0) throw IOException("Đọc ổ đĩa nguồn bị dừng đột ngột.")
                fallback.flip()
                var writePosition = position
                while (fallback.hasRemaining()) {
                    val written = output.write(fallback, writePosition)
                    if (written <= 0) throw IOException("Ghi ổ đĩa nhân bản bị dừng đột ngột.")
                    writePosition += written
                }
                // Positional writes do not advance FileChannel.position().
                // Keep it aligned so a following transferTo() cannot overwrite this fallback chunk.
                output.position(writePosition)
                position += read
                copied += read
            }
            val progress = if (progressDenominator > 0L) {
                ((copied * 100L) / progressDenominator).toInt().coerceIn(0, 99)
            } else 0
            onProgress(progress)
        }
        return copied - alreadyCopied
    }
}
