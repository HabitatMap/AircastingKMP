package pl.llp.aircasting.diagnostics

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readString
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LogFileTest {
  private val dir = newTemporaryDirectory()
  private val file = LogFile(dir, maxBytes = 10)

  @AfterTest
  fun deleteDirectory() = deleteRecursively(dir)

  @Test
  fun `lines are appended until the file is full`() {
    file.append("one\n")
    file.append("two\n")

    assertEquals(listOf("one\ntwo\n"), file.paths().map(::read))
  }

  @Test
  fun `a full file becomes the previous one and writing starts afresh`() {
    file.append("0123456789\n")
    file.append("abc\n")

    assertEquals(listOf("0123456789\n", "abc\n"), file.paths().map(::read))
  }

  @Test
  fun `only one previous file is kept so the log never outgrows twice the limit`() {
    file.append("first line\n")
    file.append("second line\n")
    file.append("third\n")

    assertEquals(listOf("second line\n", "third\n"), file.paths().map(::read))
  }

  @Test
  fun `files names both files oldest first even before they exist`() {
    assertEquals(listOf("aircasting.1.log", "aircasting.log"), file.files.map { it.name })
  }

  @Test
  fun `a file from an earlier run is appended to`() {
    file.append("before restart\n")

    LogFile(dir, maxBytes = 100).append("after\n")

    assertEquals(listOf("before restart\nafter\n"), file.paths().map(::read))
  }
}

internal fun newTemporaryDirectory(): Path =
  Path(SystemTemporaryDirectory, "logfile-test-${Random.nextLong().toULong()}").also(SystemFileSystem::createDirectories)

internal fun deleteRecursively(path: Path) {
  if (SystemFileSystem.metadataOrNull(path)?.isDirectory == true) SystemFileSystem.list(path).forEach(::deleteRecursively)
  SystemFileSystem.delete(path, mustExist = false)
}

internal fun read(path: Path): String = SystemFileSystem.source(path).buffered().use { it.readString() }
