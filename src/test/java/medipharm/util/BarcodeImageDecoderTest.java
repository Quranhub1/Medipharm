package medipharm.util;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BarcodeImageDecoderTest {
    @TempDir Path temporaryDirectory;

    @Test
    void decodesCode128MedicineBarcodeImage() throws Exception {
        String expected = "05012345678901";
        BitMatrix matrix = new MultiFormatWriter().encode(expected, BarcodeFormat.CODE_128, 520, 140);
        Path image = temporaryDirectory.resolve("medicine-barcode.png");
        MatrixToImageWriter.writeToPath(matrix, "PNG", image);

        assertEquals(expected, BarcodeImageDecoder.decode(image));
    }
}
