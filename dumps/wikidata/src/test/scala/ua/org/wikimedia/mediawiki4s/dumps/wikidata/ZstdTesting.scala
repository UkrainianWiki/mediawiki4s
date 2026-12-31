package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.ByteArrayOutputStream

import scala.util.Using

import com.github.luben.zstd.{ZstdCompressCtx, ZstdOutputStreamNoFinalizer}

/** Packs as programs for zstd do. */
object ZstdTesting:

  /** One frame, which tells how much it holds and has a checksum. */
  def zstd(bytes: Array[Byte]): Array[Byte] =
    Using.resource(ZstdCompressCtx())(_.setChecksum(true).setContentSize(true).compress(bytes))

  /** One frame that does not tell how much it holds, as of a program that reads a pipe. */
  def zstdStream(bytes: Array[Byte]): Array[Byte] =
    val packed = ByteArrayOutputStream()
    Using.resource(ZstdOutputStreamNoFinalizer(packed).setChecksum(true))(_.write(bytes))
    packed.toByteArray
