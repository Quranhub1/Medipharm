package medipharm;

import org.junit.jupiter.api.Test;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class FxmlDocumentTest {
    @Test void everyFxmlViewIsWellFormedXml() throws Exception {
        Path views=Path.of("src","views");
        assertTrue(Files.isDirectory(views),"FXML view directory is missing");
        var factory=DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        try(var files=Files.list(views)){
            var fxmlFiles=files.filter(path->path.toString().endsWith(".fxml")).toList();
            assertFalse(fxmlFiles.isEmpty(),"No FXML views were found");
            for(Path file:fxmlFiles){
                assertDoesNotThrow(()->factory.newDocumentBuilder().parse(file.toFile()),
                        ()->"Malformed FXML: "+file);
            }
        }
    }
}
