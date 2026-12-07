package com.acgurl.cucbell.data.db

import androidx.room.migration.Migration

/**
 * Room 正式迁移清单。
 *
 * 当前数据库仍是 v1（首版）。后续任何表结构变更都必须：
 * 1. 提升 [AppDatabase] 的 version；
 * 2. 在这里追加 `Migration(old, new)`，用 SQL 保留用户已同步的课表/待办/闹钟台账；
 * 3. 在 androidTest 用 `MigrationTestHelper` 覆盖升级路径。
 *
 * 明确不使用 `fallbackToDestructiveMigration`：清库会让离线缓存、提醒计划和闹钟台账一起消失。
 */
object Migrations {
    val ALL: Array<Migration> = emptyArray()
}