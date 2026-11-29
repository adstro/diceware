package dev.adstro.diceware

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
