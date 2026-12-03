package com.nextaicommerce.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

class TablePagingTest {
    @Test void acceptsOnlyStandardPageSizes() {
        for (int value : new int[]{25, 50, 100}) assertThat(TablePaging.size(value)).isEqualTo(value);
        for (int value : new int[]{-1, 0, 1, 26, 200, Integer.MAX_VALUE})
            assertThat(TablePaging.size(value)).isEqualTo(25);
    }
    @Test void savedRowsAreResolvedBeforeTheFirstReadAndExplicitUrlsWin(){
        for(int value:new int[]{25,50,100}){
            assertThat(TablePaging.preferred(25,false,Integer.toString(value))).isEqualTo(value);
            assertThat(TablePaging.preferred(value,true,"50")).isEqualTo(value);
        }
        for(String invalid:new String[]{null,"","200","-1","not-a-number"})
            assertThat(TablePaging.preferred(25,false,invalid)).isEqualTo(25);
        assertThat(TablePaging.preferred(200,true,"50")).isEqualTo(25);
    }
}
