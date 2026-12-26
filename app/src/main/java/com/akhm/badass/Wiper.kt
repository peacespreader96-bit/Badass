package com.akhm.badass

import android.content.Context
import java.io.File
import java.nio.file.Files

object Wiper {
    private val PRESERVED = setOf("lib", "code_cache")

    fun wipe(context: Context) {
        val root = context.dataDir ?: return
        val children = root.listFiles() ?: return
        for (child in children) {
            if (child.name in PRESERVED) continue
            deleteRecursively(child)
        }
    }

    private fun deleteRecursively(target: File) {
        try {
            val isSymlink = try {
                Files.isSymbolicLink(target.toPath())
            } catch (_: Throwable) {
                true
            }
            if (!isSymlink && target.isDirectory) {
                target.setReadable(true, true)
                target.setWritable(true, true)
                target.setExecutable(true, true)
                val entries = target.listFiles()
                if (entries != null) {
                    for (entry in entries) {
                        deleteRecursively(entry)
                    }
                }
            } else if (!isSymlink) {
                target.setWritable(true, true)
            }
            target.delete()
        } catch (_: Throwable) {
            // Best-effort per entry so one stubborn file never aborts wiping the rest.
        }
    }
}
