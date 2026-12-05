package dev.adstro.diceware

import okio.FileHandle
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Sink

/** A file system whose disk fills up when [full] is set: nothing more can be written or moved. */
internal class FullDisk(delegate: FileSystem) : ForwardingFileSystem(delegate) {
    var full = false

    override fun sink(file: Path, mustCreate: Boolean): Sink {
        if (full) throw IOException("No space left on device")
        return super.sink(file, mustCreate)
    }

    override fun atomicMove(source: Path, target: Path) {
        if (full) throw IOException("No space left on device")
        super.atomicMove(source, target)
    }
}

/** A file system whose open files can no longer be read once [broken] is set, as if changed or failing. */
internal class BreakableReads(delegate: FileSystem) : ForwardingFileSystem(delegate) {
    var broken = false

    override fun openReadOnly(file: Path): FileHandle {
        val handle = super.openReadOnly(file)
        return object : FileHandle(readWrite = false) {
            override fun protectedRead(fileOffset: Long, array: ByteArray, arrayOffset: Int, byteCount: Int): Int {
                if (broken) throw IOException("Input/output error")
                return handle.read(fileOffset, array, arrayOffset, byteCount)
            }

            override fun protectedSize() = handle.size()

            override fun protectedClose() = handle.close()

            override fun protectedWrite(fileOffset: Long, array: ByteArray, arrayOffset: Int, byteCount: Int) =
                throw IOException("Read only")

            override fun protectedFlush() = Unit

            override fun protectedResize(size: Long) = throw IOException("Read only")
        }
    }
}
