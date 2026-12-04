package com.nextaicommerce.platform.receiving;

import static org.assertj.core.api.Assertions.assertThat;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InventoryCaseDisplayTest {
    private InventoryRepository.InventoryView row(String quantity,String pack){
        var q=new BigDecimal(quantity);
        return new InventoryRepository.InventoryView(UUID.randomUUID(),"Item","0001","UPC",null,
            q,BigDecimal.ONE,BigDecimal.TEN,"USD","FIFO",null,null,"FINAL",q,null,null,
            null,"MAIN","Storage",null,null,q,BigDecimal.ONE,1,null,null,
            pack==null?null:new BigDecimal(pack));
    }
    @Test void displaysFullCasesAndLooseEachesWithoutRoundingIntoAnotherCase(){
        assertThat(row("24","12").onHandDisplay()).isEqualTo("2 cases");
        assertThat(row("25","12").onHandDisplay()).isEqualTo("2 cases + 1 each");
        assertThat(row("12","12").onHandDisplay()).isEqualTo("1 case");
        assertThat(row("7","12").onHandDisplay()).isEqualTo("0 cases + 7 each");
        assertThat(row("0","12").onHandDisplay()).isEqualTo("0 cases");
        assertThat(row("24.5000","12.0000").onHandDisplay()).isEqualTo("2 cases + 0.5 each");
    }
    @Test void unknownOrInvalidPackRemainsEaches(){
        for(String pack:new String[]{null,"0","-1","1","1.5"})
            assertThat(row("7",pack).onHandDisplay()).isEqualTo("7 each");
    }
    @Test void displayDoesNotChangeEachQuantitiesReservationsOrCosts(){
        var r=row("25","12");r.onHandDisplay();
        assertThat(r.quantity()).isEqualByComparingTo("25");
        assertThat(r.reservedUnits()).isEqualTo("1");
        assertThat(r.availableUnits()).isEqualTo("24");
        assertThat(r.unitCostDisplay()).isEqualTo("10.00");
        assertThat(r.onHandTitle()).contains("25 each","12 each per current catalogue case","not sealed-carton count");
    }
    @Test void realOnHandCellKeepsEachSortAndExportAndAccessibleCaseExplanation() throws Exception {
        String template=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/templates/inventory.html"));
        int start=template.indexOf("<td class=\"inventory-on-hand\"");
        String fragment=template.substring(start,template.indexOf("</td>",start)+5);
        var engine=new org.thymeleaf.spring6.SpringTemplateEngine();
        engine.setTemplateResolver(new org.thymeleaf.templateresolver.StringTemplateResolver());
        var context=new org.thymeleaf.context.Context();context.setVariable("row",row("25","12"));context.setVariable("canEditCatalog",true);
        String html=engine.process(fragment,context);
        assertThat(html).contains("25 each","(2 cases + 1 ea)","data-sort-value=\"25\"","data-export-value=\"25 each\"",
            "data-inventory-case-edit","1 case = 12 units");
        assertThat(html).doesNotContain("Use oldest stock first");
        context.setVariable("row",row("24.5000","12"));
        assertThat(engine.process(fragment,context)).contains("24.5 each","(2 cases + 0.5 ea)","data-export-value=\"24.5 each\"");
    }
    @Test void exactEachesAndCaseDetailsShareTheSameUnroundedBasis(){
        var r=row("25.5000","6");
        assertThat(r.onHandEachDisplay()).isEqualTo("25.5 each");
        assertThat(r.onHandCaseDetail()).isEqualTo("(4 cases + 1.5 ea)");
        assertThat(r.availableEachDisplay()).isEqualTo("24.5 each");
        assertThat(r.availableCaseDetail()).isEqualTo("(4 cases + 0.5 ea)");
        assertThat(r.caseBasisDisplay()).isEqualTo("1 case = 6 units");
        assertThat(row("0","6").onHandCaseDetail()).isEqualTo("(0 cases)");
        assertThat(row("0","6").availableEachDisplay()).isEqualTo("0 each");
        assertThat(row("6","6").onHandCaseDetail()).isEqualTo("(1 case)");
        for(String pack:new String[]{null,"0","-1","1.5"}){
            assertThat(row("7",pack).caseBasisDisplay()).isEqualTo("Set case size");
            assertThat(row("7",pack).onHandCaseDetail()).isNull();
            assertThat(row("7",pack).availableCaseDetail()).isNull();
        }
        assertThat(row("7","1").caseBasisDisplay()).isEqualTo("1 unit");
        assertThat(row("7","1").onHandCaseDetail()).isNull();
    }

}
