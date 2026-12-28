package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class LoadedPdfDocument(
    val file: File,
    val displayName: String,
    val totalPages: Int,
    val fileSizeBytes: Long,
)

data class ExtractedPdfRange(
    val file: File,
    val bytes: ByteArray,
    val fromPage: Int,
    val toPage: Int,
) {
    val pageCount: Int get() = (toPage - fromPage + 1).coerceAtLeast(0)
    val sizeBytes: Long get() = bytes.size.toLong()
}

class PdfRangeExtractor(private val context: Context) {

    private val rendererMutex = Mutex()
    private val sourceCacheFile = File(context.cacheDir, "active_source.pdf")
    private val extractedCacheDir = File(context.cacheDir, "extracted_ranges").apply { mkdirs() }

    suspend fun importPdf(uri: Uri): LoadedPdfDocument = withContext(Dispatchers.IO) {
        rendererMutex.withLock {
            var displayName = "Document.pdf"
            var fileSize = 0L
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        displayName = cursor.getString(nameIndex).ifBlank { "Document.pdf" }
                    }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        fileSize = cursor.getLong(sizeIndex)
                    }
                }
            }

            // Copy to private cache for fast random-access rendering across 200+ page documents
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(sourceCacheFile).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            } ?: throw IllegalStateException("Unable to read selected PDF file.")

            if (fileSize <= 0L) {
                fileSize = sourceCacheFile.length()
            }

            val totalPages = ParcelFileDescriptor.open(
                sourceCacheFile,
                ParcelFileDescriptor.MODE_READ_ONLY,
            ).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    renderer.pageCount
                }
            }

            if (totalPages <= 0) {
                throw IllegalStateException("This PDF contains no readable pages.")
            }

            LoadedPdfDocument(
                file = sourceCacheFile,
                displayName = displayName,
                totalPages = totalPages,
                fileSizeBytes = fileSize,
            )
        }
    }

    /**
     * Extracts pages [fromPage..toPage] (1-indexed, inclusive) into a smaller temporary PDF 1.4 file
     * containing JPEG DCTDecode image XObjects so the payload stays compact and safely under the
     * 20 MB inline limit while preserving Sinhala, Tamil, scanned pages, formulas, and tables.
     */
    suspend fun extractRange(
        sourceFile: File,
        fromPage: Int,
        toPage: Int,
    ): ExtractedPdfRange = withContext(Dispatchers.IO) {
        rendererMutex.withLock {
            // Clear older temporary extracted files to avoid bloating cache storage
            extractedCacheDir.listFiles()?.forEach { it.delete() }

            val pageCount = (toPage - fromPage + 1).coerceAtLeast(1)

            // Dynamic resolution & JPEG quality budget keeping total extracted PDF safely under ~12 MB
            val maxDimensionPx = when {
                pageCount <= 10 -> 1320
                pageCount <= 20 -> 1100
                pageCount <= 35 -> 880
                pageCount <= 60 -> 720
                else -> 580
            }
            val jpegQuality = when {
                pageCount <= 10 -> 76
                pageCount <= 20 -> 68
                pageCount <= 35 -> 60
                pageCount <= 60 -> 50
                else -> 42
            }

            val renderedPages = ArrayList<EncodedPdfPage>(pageCount)

            ParcelFileDescriptor.open(
                sourceFile,
                ParcelFileDescriptor.MODE_READ_ONLY,
            ).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val safeFrom = fromPage.coerceIn(1, renderer.pageCount)
                    val safeTo = toPage.coerceIn(safeFrom, renderer.pageCount)

                    for (pageNum in safeFrom..safeTo) {
                        val zeroIndex = pageNum - 1
                        renderer.openPage(zeroIndex).use { page ->
                            val srcW = max(1, page.width)
                            val srcH = max(1, page.height)
                            val scale = min(
                                maxDimensionPx.toFloat() / srcW.toFloat(),
                                maxDimensionPx.toFloat() / srcH.toFloat(),
                            ).coerceAtMost(2.5f)
                            val bmpW = max(1, (srcW * scale).roundToInt())
                            val bmpH = max(1, (srcH * scale).roundToInt())

                            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            try {
                                val canvas = Canvas(bitmap)
                                canvas.drawColor(Color.WHITE)
                                page.render(
                                    bitmap,
                                    null,
                                    null,
                                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                                )
                                val jpegStream = ByteArrayOutputStream(64 * 1024)
                                bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, jpegStream)
                                renderedPages.add(
                                    EncodedPdfPage(
                                        widthPt = srcW,
                                        heightPt = srcH,
                                        pixelWidth = bmpW,
                                        pixelHeight = bmpH,
                                        jpegBytes = jpegStream.toByteArray(),
                                    ),
                                )
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }

            val pdfBytes = buildCompactPdf14(renderedPages)
            val outputFile = File(extractedCacheDir, "range_${fromPage}_to_${toPage}.pdf")
            FileOutputStream(outputFile).use { it.write(pdfBytes) }

            ExtractedPdfRange(
                file = outputFile,
                bytes = pdfBytes,
                fromPage = fromPage,
                toPage = toPage,
            )
        }
    }

    private data class EncodedPdfPage(
        val widthPt: Int,
        val heightPt: Int,
        val pixelWidth: Int,
        val pixelHeight: Int,
        val jpegBytes: ByteArray,
    )

    private fun buildCompactPdf14(pages: List<EncodedPdfPage>): ByteArray {
        val out = ByteArrayOutputStream(pages.sumOf { it.jpegBytes.size + 512 })
        val offsets = mutableListOf<Int>()
        val ascii = Charsets.ISO_8859_1

        fun writeAscii(text: String) {
            out.write(text.toByteArray(ascii))
        }

        // PDF 1.4 Header with binary marker comment
        writeAscii("%PDF-1.4\n")
        out.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

        val totalObjects = 2 + pages.size * 3
        offsets.add(0) // Object 0 placeholder

        // Object 1: Catalog
        offsets.add(out.size())
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        // Object 2: Pages tree
        val kids = pages.indices.joinToString(" ") { idx -> "${3 + idx * 3} 0 R" }
        offsets.add(out.size())
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>\nendobj\n")

        // Page + Content + Image XObject triplets
        pages.forEachIndexed { idx, page ->
            val pageObjId = 3 + idx * 3
            val contentObjId = 4 + idx * 3
            val imageObjId = 5 + idx * 3

            // Page dictionary
            offsets.add(out.size())
            writeAscii(
                "$pageObjId 0 obj\n" +
                    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${page.widthPt} ${page.heightPt}] " +
                    "/Resources << /XObject << /Im0 $imageObjId 0 R >> >> " +
                    "/Contents $contentObjId 0 R >>\n" +
                    "endobj\n",
            )

            // Content stream drawing full-page image
            val contentCmd = "q ${page.widthPt} 0 0 ${page.heightPt} 0 0 cm /Im0 Do Q\n"
            val contentBytes = contentCmd.toByteArray(ascii)
            offsets.add(out.size())
            writeAscii(
                "$contentObjId 0 obj\n" +
                    "<< /Length ${contentBytes.size} >>\n" +
                    "stream\n",
            )
            out.write(contentBytes)
            writeAscii("endstream\nendobj\n")

            // JPEG DCTDecode Image XObject
            offsets.add(out.size())
            writeAscii(
                "$imageObjId 0 obj\n" +
                    "<< /Type /XObject /Subtype /Image " +
                    "/Width ${page.pixelWidth} /Height ${page.pixelHeight} " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                    "/Filter /DCTDecode /Length ${page.jpegBytes.size} >>\n" +
                    "stream\n",
            )
            out.write(page.jpegBytes)
            writeAscii("\nendstream\nendobj\n")
        }

        // Cross-reference table
        val xrefOffset = out.size()
        writeAscii("xref\n0 ${totalObjects + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (i in 1..totalObjects) {
            writeAscii(String.format(Locale.US, "%010d 00000 n \n", offsets[i]))
        }

        // Trailer
        writeAscii(
            "trailer\n" +
                "<< /Size ${totalObjects + 1} /Root 1 0 R >>\n" +
                "startxref\n$xrefOffset\n%%EOF\n",
        )

        return out.toByteArray()
    }
}

fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}
