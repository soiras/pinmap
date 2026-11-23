package com.sinus.pinmap.ui.utils

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sinus.pinmap.data.database.PinmapDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 数据库快照备份。
 *
 * 只备份 pinmap_database 本身，不打包 files/ 下的媒体：媒体是独立文件，数据库被清空时
 * 它们通常还在（2026-11 那次事故就是如此），而把几百个媒体文件塞进每次快照会让备份
 * 从几十 KB 膨胀到几百 MB。需要“连图片一起带走”时用设置页的 .pinmap 导出。
 *
 * 自动备份由 [PinmapDatabase] 的 onOpen 回调触发，在单线程池里执行，不阻塞启动。
 * 恢复采用“排队 + 下次启动应用”的方式：不关闭正在使用的库，避免界面拿到已关闭的实例。
 */
object DatabaseBackup {

    private const val TAG = "Soiras-DatabaseBackup"
    private const val DB_NAME = "pinmap_database"
    private const val DIR_NAME = "db_backup"
    private const val INDEX_NAME = "index.json"
    private const val PENDING_NAME = "pending_restore.db"
    private const val SNAPSHOT_PREFIX = "pinmap_"
    private const val PRE_RESTORE_PREFIX = "pre_restore_"
    private const val MAX_BACKUPS = 5
    private const val MAX_TOTAL_BYTES = 20L * 1024 * 1024
    private const val MIN_INTERVAL_MS = 24L * 60 * 60 * 1000

    private val mExecutor = Executors.newSingleThreadExecutor()

    data class BackupInfo(
        val file: File,
        val createdAt: Long,
        val size: Long,
        val pinCount: Long,
        val categoryCount: Long,
        val version: Int
    )

    /** onOpen 里调用：是否真的写一份由时间与行数决定，失败只记日志，不影响启动。 */
    fun scheduleAutoBackup(context: Context, db: SupportSQLiteDatabase) {
        val appContext = context.applicationContext
        mExecutor.execute {
            try {
                autoBackup(appContext, db)
            } catch (e: Exception) {
                Log.e(TAG, "自动备份失败：${e.message}")
            }
        }
    }

    /**
     * Application.onCreate 里、Room 打开之前同步调用：先把当前库留一份。
     * 不能只依赖 onOpen——Room 触发破坏性重建时，onOpen 的快照已经拍在被清空之后了。
     */
    fun snapshotBeforeOpen(context: Context) {
        try {
            val appContext = context.applicationContext
            val dbFile = appContext.getDatabasePath(DB_NAME)
            if (!dbFile.exists()) return
            // 此刻 Room 还没打开：先把 WAL 合并回主库，保证复制出来的 .db 是完整的
            try {
                SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                    db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { }
                }
            } catch (e: Exception) {
                Log.e(TAG, "启动前 checkpoint 失败：${e.message}")
            }
            val info = snapshotInfo(dbFile) ?: return
            if (info.pinCount <= 0 && info.categoryCount <= 0) return
            val latest = listBackups(appContext).firstOrNull()
            if (latest != null &&
                latest.pinCount == info.pinCount &&
                latest.categoryCount == info.categoryCount
            ) {
                return
            }
            backupNow(appContext, null)
        } catch (e: Exception) {
            Log.e(TAG, "启动前快照失败：${e.message}")
        }
    }

    private fun autoBackup(context: Context, db: SupportSQLiteDatabase) {
        val pins = countRows(db, "pins")
        val categories = countRows(db, "categories")
        val now = System.currentTimeMillis()
        val latest = listBackups(context).firstOrNull()
        if (latest != null &&
            now - latest.createdAt < MIN_INTERVAL_MS &&
            latest.pinCount == pins &&
            latest.categoryCount == categories
        ) {
            return
        }
        val info = backupNow(context, db)
        Log.e(TAG, "自动备份：${info?.file?.name ?: "跳过"}（pins=$pins categories=$categories）")
    }

    /** 立即生成一份快照。db 传 null 时不执行 checkpoint（备份仍可复制文件）。 */
    fun backupNow(context: Context, db: SupportSQLiteDatabase?): BackupInfo? {
        val appContext = context.applicationContext
        val dbFile = appContext.getDatabasePath(DB_NAME)
        if (!dbFile.exists()) return null
        // WAL 未落盘时，复制 .db 会丢掉最近写入，先把它合并回主库
        if (db != null) {
            try {
                db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { }
            } catch (e: Exception) {
                Log.e(TAG, "wal_checkpoint 失败：${e.message}")
            }
        }
        val dir = ensureDir(appContext)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val target = File(dir, "$SNAPSHOT_PREFIX$stamp.db")
        val temp = File(dir, "$SNAPSHOT_PREFIX$stamp.db.tmp")
        return try {
            dbFile.copyTo(temp, overwrite = true)
            if (!temp.renameTo(target)) {
                temp.delete()
                return null
            }
            val info = snapshotInfo(target) ?: return null
            val entries = listBackups(appContext).filter { it.file != target }.toMutableList()
            entries.add(0, info)
            prune(entries)
            writeIndex(appContext, entries)
            Log.e(TAG, "已备份 ${target.name}：pins=${info.pinCount} categories=${info.categoryCount} size=${info.size}")
            info
        } catch (e: Exception) {
            Log.e(TAG, "备份失败：${e.message}")
            temp.delete()
            null
        }
    }

    fun listBackups(context: Context): List<BackupInfo> {
        val appContext = context.applicationContext
        val indexFile = File(ensureDir(appContext), INDEX_NAME)
        if (!indexFile.exists()) return emptyList()
        return try {
            val array = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val json = array.optJSONObject(i) ?: continue
                    val name = json.optString("name")
                    if (name.isBlank()) continue
                    val file = File(ensureDir(appContext), name)
                    if (!file.exists()) continue
                    add(
                        BackupInfo(
                            file = file,
                            createdAt = json.optLong("createdAt", file.lastModified()),
                            size = json.optLong("size", file.length()),
                            pinCount = json.optLong("pins", -1),
                            categoryCount = json.optLong("categories", -1),
                            version = json.optInt("version", -1)
                        )
                    )
                }
            }.sortedByDescending { it.createdAt }
        } catch (e: Exception) {
            Log.e(TAG, "读取备份索引失败：${e.message}")
            emptyList()
        }
    }

    /**
     * 把选中的快照排队，下次启动时由 [applyPendingRestore] 覆盖当前库。
     * 不在这里直接覆盖：界面各处都持有 Room 实例，运行中替换文件会让它们读到废库。
     */
    fun restore(context: Context, info: BackupInfo): Boolean {
        val appContext = context.applicationContext
        if (info.version > PinmapDatabase.DATABASE_VERSION) {
            Log.e(TAG, "拒绝恢复：备份版本 ${info.version} 高于当前 ${PinmapDatabase.DATABASE_VERSION}")
            return false
        }
        return try {
            val pending = File(ensureDir(appContext), PENDING_NAME)
            info.file.copyTo(pending, overwrite = true)
            Log.e(TAG, "恢复已排队：${info.file.name}（${info.pinCount} 个标记），下次启动生效")
            true
        } catch (e: Exception) {
            Log.e(TAG, "排队恢复失败：${e.message}")
            false
        }
    }

    /** 由 Application.onCreate 在打开数据库之前调用。返回是否真的执行了恢复。 */
    fun applyPendingRestore(context: Context): Boolean {
        val appContext = context.applicationContext
        val dir = File(appContext.filesDir, DIR_NAME)
        val pending = File(dir, PENDING_NAME)
        if (!pending.exists()) return false
        val info = snapshotInfo(pending)
        if (info != null && info.version > PinmapDatabase.DATABASE_VERSION) {
            Log.e(TAG, "丢弃排队的恢复：备份版本 ${info.version} 高于当前 ${PinmapDatabase.DATABASE_VERSION}")
            pending.delete()
            return false
        }
        val dbFile = appContext.getDatabasePath(DB_NAME)
        val preRestore = File(
            dir,
            "$PRE_RESTORE_PREFIX${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.db"
        )
        return try {
            dbFile.parentFile?.mkdirs()
            if (dbFile.exists()) {
                dbFile.copyTo(preRestore, overwrite = true)
            }
            deleteIfExists(File(dbFile.path + "-wal"))
            deleteIfExists(File(dbFile.path + "-shm"))
            deleteIfExists(File(dbFile.path + "-journal"))
            pending.copyTo(dbFile, overwrite = true)
            pending.delete()
            Log.e(TAG, "已应用恢复，恢复前副本=${preRestore.name}，库版本=${info?.version ?: -1}")
            true
        } catch (e: Exception) {
            Log.e(TAG, "应用恢复失败：${e.message}")
            false
        }
    }

    private fun snapshotInfo(file: File): BackupInfo? = try {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            var version = -1
            db.rawQuery("PRAGMA user_version", null).use { cursor ->
                if (cursor.moveToFirst()) version = cursor.getInt(0)
            }
            var pins = -1L
            db.rawQuery("SELECT COUNT(*) FROM pins", null).use { cursor ->
                if (cursor.moveToFirst()) pins = cursor.getLong(0)
            }
            var categories = -1L
            db.rawQuery("SELECT COUNT(*) FROM categories", null).use { cursor ->
                if (cursor.moveToFirst()) categories = cursor.getLong(0)
            }
            BackupInfo(file, file.lastModified(), file.length(), pins, categories, version)
        }
    } catch (e: Exception) {
        Log.e(TAG, "读取快照信息失败：${e.message}")
        null
    }

    private fun countRows(db: SupportSQLiteDatabase, table: String): Long = try {
        db.query("SELECT COUNT(*) FROM `$table`").use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else -1L
        }
    } catch (e: Exception) {
        -1L
    }

    private fun prune(entries: MutableList<BackupInfo>) {
        val kept = mutableListOf<BackupInfo>()
        var total = 0L
        for (entry in entries.sortedByDescending { it.createdAt }) {
            val tooMany = kept.size >= MAX_BACKUPS
            val tooLarge = total + entry.size > MAX_TOTAL_BYTES
            if (tooMany || tooLarge) {
                deleteIfExists(entry.file)
            } else {
                kept.add(entry)
                total += entry.size
            }
        }
        entries.clear()
        entries.addAll(kept)
    }

    private fun writeIndex(context: Context, entries: List<BackupInfo>) {
        val array = JSONArray()
        entries.forEach { info ->
            array.put(
                JSONObject().apply {
                    put("name", info.file.name)
                    put("createdAt", info.createdAt)
                    put("size", info.size)
                    put("pins", info.pinCount)
                    put("categories", info.categoryCount)
                    put("version", info.version)
                }
            )
        }
        try {
            File(ensureDir(context), INDEX_NAME).writeText(array.toString())
        } catch (e: Exception) {
            Log.e(TAG, "写入备份索引失败：${e.message}")
        }
    }

    private fun ensureDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    private fun deleteIfExists(file: File) {
        try {
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }
}
