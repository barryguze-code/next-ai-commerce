package com.nextaicommerce.platform.sync;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

class AmazonSpApiClientSafetyTest {
    @Test void supplierPermitIsTypedAndRequiresExplicitLivePolicyAndCurrentOwnership(){var credentials=org.mockito.Mockito.mock(com.nextaicommerce.platform.web.MarketplaceCredentialService.class);var client=new AmazonSpApiClient(credentials,new tools.jackson.databind.ObjectMapper());var tenant=java.util.UUID.randomUUID();var store=java.util.UUID.randomUUID();org.assertj.core.api.Assertions.assertThatThrownBy(()->client.supplierQuantity(tenant,store,"seller","SKU","US",3,()->true)).isInstanceOf(IllegalStateException.class);var policy=new com.nextaicommerce.platform.supplierinventory.SupplierPublicationPolicy(true,"LIVE",false,false,java.time.Instant.now().minusSeconds(1).toString());org.springframework.test.util.ReflectionTestUtils.setField(client,"supplierPublicationPolicy",policy);org.assertj.core.api.Assertions.assertThatThrownBy(()->client.supplierQuantity(tenant,store,"seller","SKU","US",3,()->false)).isInstanceOf(IllegalStateException.class);org.springframework.test.util.ReflectionTestUtils.setField(client,"writeEnabled",false);org.assertj.core.api.Assertions.assertThatThrownBy(()->client.patch(tenant,store,"/listings/2021-08-01/items/seller/SKU","{}" )).isInstanceOf(IllegalStateException.class);org.mockito.Mockito.verifyNoInteractions(credentials);}
    @Test void localWriteBlockRunsBeforeCredentialsOrNetwork(){
        var credentials=org.mockito.Mockito.mock(com.nextaicommerce.platform.web.MarketplaceCredentialService.class);
        var client=new AmazonSpApiClient(credentials,new tools.jackson.databind.ObjectMapper());
        org.springframework.test.util.ReflectionTestUtils.setField(client,"writeEnabled",false);
        var tenant=java.util.UUID.randomUUID();var connection=java.util.UUID.randomUUID();
        org.assertj.core.api.Assertions.assertThatThrownBy(()->client.patch(tenant,connection,"/listings/2021-08-01/items/SKU","{}"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("No request was sent");
        org.assertj.core.api.Assertions.assertThatThrownBy(()->client.post(tenant,connection,"/mfn/v0/shipments","{}"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("No request was sent");
        org.assertj.core.api.Assertions.assertThatThrownBy(()->client.deleteAt(tenant,connection,"https://sellingpartnerapi-na.amazon.com","/mfn/v0/shipments/id"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("No request was sent");
        org.mockito.Mockito.verifyNoInteractions(credentials);
    }
    @Test void localReadPolicyAllowsQueriesAndBlocksMarketplaceChanges(){
        assertThat(AmazonSpApiClient.readOnlyOperation("GET","/orders/v0/orders")).isTrue();
        assertThat(AmazonSpApiClient.readOnlyOperation("POST","/products/fees/v0/items/B012345678/feesEstimate")).isTrue();
        assertThat(AmazonSpApiClient.readOnlyOperation("POST","/products/fees/v0/items/not-ASIN/feesEstimate")).isFalse();
        assertThat(AmazonSpApiClient.readOnlyOperation("POST","/reports/2021-06-30/reports")).isTrue();
        assertThat(AmazonSpApiClient.readOnlyOperation("POST","/batches/products/pricing/v0/itemOffers")).isTrue();
        assertThat(AmazonSpApiClient.readOnlyOperation("POST","/mfn/v0/eligibleShippingServices")).isTrue();
        assertThat(AmazonSpApiClient.readOnlyOperation("POST","/products/fees/v0/listings/SKU%20FBA/feesEstimate")).isTrue();
        assertThat(AmazonSpApiClient.readOnlyOperation("POST","/products/fees/v0/listings/SKU/other")).isFalse();
        assertThat(AmazonSpApiClient.readOnlyOperation("PATCH","/listings/2021-08-01/items/SKU")).isFalse();
        assertThat(AmazonSpApiClient.readOnlyOperation("POST","/mfn/v0/shipments")).isFalse();
        assertThat(AmazonSpApiClient.readOnlyOperation("DELETE","/mfn/v0/shipments/id")).isFalse();
    }
}
