package medipharm.services;

import medipharm.models.Medicine;
import medipharm.models.SaleLine;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;

class ApplicationServiceValidationTest {
    @Test void inventoryServiceRejectsInvalidFormAmountsBeforePersistence() {
        assertThrows(IllegalArgumentException.class, () ->
                InventoryService.addFromForm("Medicine","10 mg","not-money","5","B-1",
                        LocalDate.now().plusYears(1),"123","Analgesics","2.00","Tablet",10));
    }

    @Test void patientServiceValidatesAgeAtTheApplicationBoundary() {
        assertThrows(IllegalArgumentException.class, () ->
                PatientService.registerFromForm("P-1","Test Patient","0700000000",
                        "not-a-number","OTHER",null,null));
    }

    @Test void dispensingServiceValidatesQuantityAtTheApplicationBoundary() {
        assertThrows(IllegalArgumentException.class, () ->
                DispensingService.dispenseFromForm(1,null,"2.5","tester",null,null));
    }

    @Test void purchasingServiceValidatesQuantityAtTheApplicationBoundary() {
        assertThrows(IllegalArgumentException.class, () ->
                PurchasingService.receiveFromForm(1,null,1,"0","2.50","tester"));
    }

    @Test void salesServiceValidatesCartQuantitiesAndPreviewsExactTotals() {
        Medicine medicine = new Medicine(1,"Test Medicine","10 mg",12.34,10,
                null,"B-1",LocalDate.now().plusYears(1).toString(),null,null,"Other",5.00,"Tablet");
        SaleLine line = SalesService.addCartLine(medicine,"2",1);
        assertEquals(3,line.getQuantity());
        assertThrows(IllegalArgumentException.class,() -> SalesService.addCartLine(medicine,"10",0));
        SalesService.CartTotals totals = SalesService.previewTotals(
                java.util.List.of(line),"2.34","40.00");
        assertEquals(37.02,totals.subtotal(),0.0001);
        assertEquals(34.68,totals.total(),0.0001);
        assertEquals(5.32,totals.change(),0.0001);
    }
}
