package medipharm.services;

import medipharm.models.Medicine;
import medipharm.models.SaleLine;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;

class ApplicationServiceValidationTest {
    @Test void typedServiceResultsSeparateValidationAndSystemFailures() {
        ServiceResult<String> validation = ServiceResult.capture(() -> {
            throw new IllegalArgumentException("Invalid quantity.");
        });
        assertFalse(validation.isSuccess());
        assertEquals(ServiceResult.ErrorKind.VALIDATION, validation.errorKind());
        assertEquals("Invalid quantity.", validation.message());

        ServiceResult<String> system = ServiceResult.capture(() -> {
            throw new java.sql.SQLException("sensitive database details");
        });
        assertFalse(system.isSuccess());
        assertEquals(ServiceResult.ErrorKind.SYSTEM, system.errorKind());
        assertFalse(system.message().contains("sensitive database details"));
    }

    @Test void typedServiceResultPreservesSuccessfulValue() {
        ServiceResult<Integer> result = ServiceResult.capture(() -> 42);
        assertTrue(result.isSuccess());
        assertEquals(42, result.value());
        assertNull(result.errorKind());
    }

    @Test void typedInventoryAndPatientFormBoundariesReturnValidationErrors() {
        var inventory = InventoryService.addFromFormResult("Medicine", "10 mg", "not-money",
                "5", "B-1", LocalDate.now().plusYears(1), "123", "Analgesics", "2.00", "Tablet");
        assertFalse(inventory.isSuccess());
        assertEquals(ServiceResult.ErrorKind.VALIDATION, inventory.errorKind());

        var patient = PatientService.registerFromFormResult("P-1", "Test Patient", "0700000000",
                "not-a-number", "OTHER", null, null);
        assertFalse(patient.isSuccess());
        assertEquals(ServiceResult.ErrorKind.VALIDATION, patient.errorKind());
    }

    @Test void medicineViewModelCarriesStockThresholdAndIntegerMoney() {
        var view = new medipharm.models.view.MedicineView(1, "Medicine", "10 mg", "Tablet",
                "B-1", "2027-12-31", 4, 5, 1250L, 800L, "123456", "Analgesics");
        assertEquals(4, view.stock());
        assertEquals(5, view.lowStockLevel());
        assertEquals(1250L, view.sellingPriceCents());
        assertEquals(800L, view.costPriceCents());
    }

    @Test void typedSalesDispensingAndPurchasingBoundariesClassifyInvalidRequests() {
        var sale = SalesService.checkoutResult(null, java.util.List.of(), 0, 0, "CASH");
        assertFalse(sale.isSuccess());
        assertEquals(ServiceResult.ErrorKind.VALIDATION, sale.errorKind());

        var dispense = DispensingService.dispenseFEFOFromFormResult(1, null,
                "not-a-quantity", "tester", null, null);
        assertFalse(dispense.isSuccess());
        assertEquals(ServiceResult.ErrorKind.VALIDATION, dispense.errorKind());

        var purchase = PurchasingService.receiveFromFormResult(1, null, 1,
                "not-a-quantity", "2.00", "tester");
        assertFalse(purchase.isSuccess());
        assertEquals(ServiceResult.ErrorKind.VALIDATION, purchase.errorKind());
    }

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
        assertThrows(IllegalArgumentException.class,() -> SalesService.addCartLine(medicine,"11",0));
        SalesService.CartTotals totals = SalesService.previewTotals(
                java.util.List.of(line),"2.34","40.00");
        assertEquals(37.02,totals.subtotal(),0.0001);
        assertEquals(34.68,totals.total(),0.0001);
        assertEquals(5.32,totals.change(),0.0001);
    }
}
