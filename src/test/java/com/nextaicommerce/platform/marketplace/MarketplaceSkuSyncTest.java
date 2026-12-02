package com.nextaicommerce.platform.marketplace;

import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import com.nextaicommerce.platform.web.*;
import com.nextaicommerce.platform.catalog.CatalogRepository;
import com.nextaicommerce.platform.sync.AmazonManualListingSync;

class MarketplaceSkuSyncTest {
    @Test void unionedRolesCannotSyncAnAccountWithoutItsOwnPermission() {
        var workspace=mock(WorkspaceAccessRepository.class);
        var sync=mock(AmazonManualListingSync.class);
        var controller=new MarketplaceSkuController(mock(MarketplaceSkuRepository.class),workspace,mock(CatalogRepository.class));
        controller.configureListingSync(sync);
        var tenant=UUID.randomUUID();var connection=UUID.randomUUID();
        var session=new MockHttpSession();
        session.setAttribute(AccountSelectionController.TENANT_ID,tenant);
        session.setAttribute(AccountSelectionController.STORE_ID,connection);
        when(workspace.findConnection(tenant,connection)).thenReturn(new WorkspaceAccessRepository.ConnectionIdentity(connection,"AMAZON","ATVPDKIKX0DER"));
        var auth=new UsernamePasswordAuthenticationToken("operator@example.test","",List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        assertThatThrownBy(()->controller.syncListings(connection,auth,session,new RedirectAttributesModelMap()))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        verifyNoInteractions(sync);
        when(workspace.canOperateAccount(tenant,auth.getName())).thenReturn(true);
        when(workspace.listAccountOptions(auth.getName(),false)).thenReturn(List.of());
        assertThatThrownBy(()->controller.syncListings(connection,auth,session,new RedirectAttributesModelMap()))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        verifyNoInteractions(sync);
    }
    @Test void authorizedStoreMemberCanRequestImport() {
        var workspace=mock(WorkspaceAccessRepository.class);var sync=mock(AmazonManualListingSync.class);
        var controller=new MarketplaceSkuController(mock(MarketplaceSkuRepository.class),workspace,mock(CatalogRepository.class));
        controller.configureListingSync(sync);
        var tenant=UUID.randomUUID();var connection=UUID.randomUUID();var session=new MockHttpSession();
        session.setAttribute(AccountSelectionController.TENANT_ID,tenant);session.setAttribute(AccountSelectionController.STORE_ID,connection);
        var auth=new UsernamePasswordAuthenticationToken("operator@example.test","",List.of(new SimpleGrantedAuthority("ROLE_OPERATOR")));
        when(workspace.findConnection(tenant,connection)).thenReturn(new WorkspaceAccessRepository.ConnectionIdentity(connection,"AMAZON"));
        when(workspace.canOperateAccount(tenant,auth.getName())).thenReturn(true);
        var store=new WorkspaceAccessRepository.ConnectionView(connection,tenant,"Account","Store","AMAZON","seller","ATVPDKIKX0DER","US","US","ACTIVE",null,true);
        when(workspace.listAccountOptions(auth.getName(),false)).thenReturn(List.of(new WorkspaceAccessRepository.AccountOption(tenant,"Account","A",null,List.of(store))));
        assertThat(controller.syncListings(connection,auth,session,new RedirectAttributesModelMap())).isEqualTo("redirect:/app/marketplace-skus");
        verify(sync).request(tenant,connection);
    }
    @Test void statusAndJsonRequestsBindRenderedStoreAndKeepReadsSeparateFromManualRequest(){
        var workspace=mock(WorkspaceAccessRepository.class);var sync=mock(AmazonManualListingSync.class);var controller=new MarketplaceSkuController(mock(MarketplaceSkuRepository.class),workspace,mock(CatalogRepository.class));controller.configureListingSync(sync);
        var tenant=UUID.randomUUID();var connection=UUID.randomUUID();var session=new MockHttpSession();session.setAttribute(AccountSelectionController.TENANT_ID,tenant);session.setAttribute(AccountSelectionController.STORE_ID,connection);
        var auth=new UsernamePasswordAuthenticationToken("operator@example.test","",List.of(new SimpleGrantedAuthority("ROLE_OPERATOR")));
        when(workspace.findConnection(tenant,connection)).thenReturn(new WorkspaceAccessRepository.ConnectionIdentity(connection,"AMAZON"));when(workspace.canOperateAccount(tenant,auth.getName())).thenReturn(true);
        var store=new WorkspaceAccessRepository.ConnectionView(connection,tenant,"Account","Store","AMAZON","seller","ATVPDKIKX0DER","US","US","ACTIVE",null,true);when(workspace.listAccountOptions(auth.getName(),false)).thenReturn(List.of(new WorkspaceAccessRepository.AccountOption(tenant,"Account","A",null,List.of(store))));
        var queued=new AmazonManualListingSync.Availability(false,"Queued",false,null,"QUEUED");when(sync.availability(tenant,connection)).thenReturn(queued);
        assertThat(controller.listingSyncState(connection,auth,session).stage()).isEqualTo("QUEUED");verify(sync,never()).request(any(),any());
        assertThatThrownBy(()->controller.listingSyncState(UUID.randomUUID(),auth,session)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatThrownBy(()->controller.syncListingsJson(UUID.randomUUID(),auth,session)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);verify(sync,never()).request(any(),any());
        assertThatThrownBy(()->controller.syncListings(UUID.randomUUID(),auth,session,new RedirectAttributesModelMap())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);verify(sync,never()).request(any(),any());
        var result=controller.syncListingsJson(connection,auth,session);assertThat(result.getStatusCode().value()).isEqualTo(200);assertThat(result.getBody().stage()).isEqualTo("QUEUED");verify(sync).request(tenant,connection);
        doThrow(new IllegalStateException("Already queued")).when(sync).request(tenant,connection);var rejected=controller.syncListingsJson(connection,auth,session);assertThat(rejected.getStatusCode().value()).isEqualTo(409);assertThat(rejected.getBody().allowed()).isFalse();assertThat(rejected.getBody().error()).isEqualTo("Already queued");
        when(workspace.canOperateAccount(tenant,auth.getName())).thenReturn(false);assertThatThrownBy(()->controller.listingSyncState(connection,auth,session)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
}
