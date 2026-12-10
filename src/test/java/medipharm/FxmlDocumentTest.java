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

    @Test void medipharmBrandingAssetsArePresentAndPackaged() {
        String[] assets = {
                "/assets/medipharm-logo.png",
                "/assets/medipharm-icon.png",
                "/assets/medipharm.ico",
                "/views/logo.png"
        };
        for (String asset : assets) {
            assertNotNull(getClass().getResource(asset),
                    () -> "Required Medipharm branding resource is missing from the application classpath: " + asset);
        }
        assertTrue(Files.isRegularFile(Path.of("src", "assets", "medipharm-logo.png")));
        assertTrue(Files.isRegularFile(Path.of("src", "assets", "medipharm-icon.png")));
        assertTrue(Files.isRegularFile(Path.of("src", "assets", "medipharm.ico")));
        assertTrue(Files.isRegularFile(Path.of("src", "views", "logo.png")));
    }

    @Test void installerDisplaysDeveloperLicenceAndConfiguresJavaFxRuntime() throws Exception {
        Path licencePath = Path.of("packaging", "Medipharm-EULA.rtf");
        assertTrue(Files.isRegularFile(licencePath), "Installer EULA is missing.");
        String licence = Files.readString(licencePath);
        assertTrue(licence.contains("JOES TECHNOLOGIES"), "EULA must identify the developer.");
        assertTrue(licence.contains("Malaba, Uganda"), "EULA must identify the developer location.");
        assertTrue(licence.contains("END USER LICENSE AGREEMENT"), "EULA heading is missing.");

        String workflow = Files.readString(Path.of(".github", "workflows", "windows-installer.yml"));
        assertTrue(workflow.contains("--license-file"), "Windows installer must display the EULA.");
        assertTrue(workflow.contains("--module-path"), "Windows launcher must package the JavaFX modules.");
        assertTrue(workflow.contains("--add-modules"), "Windows launcher must resolve the JavaFX runtime modules.");
        assertTrue(workflow.contains("smoke-test"), "Windows installer workflow must smoke-test application startup.");
    }
}
