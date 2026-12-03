package com.nextaicommerce.platform.supplierinventory;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.nextaicommerce.platform.web.*;
import com.nextaicommerce.platform.config.LocalIntegrationSafety;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

class SupplierInventoryControllerTest {
 final UUID account=UUID.randomUUID(),store=UUID.randomUUID();
 final WorkspaceAccessRepository workspace=mock(WorkspaceAccessRepository.class);
 final SupplierInventoryRepository repository=mock(SupplierInventoryRepository.class);
 final MockHttpSession session=new MockHttpSession();
 final UsernamePasswordAuthenticationToken actor=new UsernamePasswordAuthenticationToken("fixture@example.test","",List.of());
 SupplierInventoryController controller;
 @BeforeEach void setup(){session.setAttribute(AccountSelectionController.TENANT_ID,account);session.setAttribute(AccountSelectionController.STORE_ID,store);controller=new SupplierInventoryController(repository,workspace,new LocalIntegrationSafety(true));when(workspace.listAccountOptions(actor.getName(),false)).thenReturn(List.of(new WorkspaceAccessRepository.AccountOption(account,"Account","A","",List.of(new WorkspaceAccessRepository.ConnectionView(store,account,"Account","Store","AMAZON","seller","ATVPDKIKX0DER","US","","ACTIVE",null,true)))));when(workspace.findConnection(account,store)).thenReturn(new WorkspaceAccessRepository.ConnectionIdentity(store,"AMAZON","ATVPDKIKX0DER"));when(workspace.canOperateAccount(account,actor.getName())).thenReturn(true);}
 @Test void wrongStoreCannotReadOrWrite(){session.setAttribute(AccountSelectionController.STORE_ID,UUID.randomUUID());assertThatThrownBy(()->controller.scope(session,actor,false)).isInstanceOf(ResponseStatusException.class);verifyNoInteractions(repository);}
 @Test void viewersCannotChangeConfiguration(){when(workspace.canOperateAccount(account,actor.getName())).thenReturn(false);assertThat(controller.scope(session,actor,false).store()).isEqualTo(store);assertThatThrownBy(()->controller.scope(session,actor,true)).isInstanceOf(ResponseStatusException.class);verifyNoInteractions(repository);}
 @Test void staleOriginCannotPauseAnotherSelectedContext(){assertThatThrownBy(()->controller.zero(UUID.randomUUID(),Map.of("originAccount",UUID.randomUUID().toString(),"originStore",store.toString()),session,actor)).isInstanceOf(ResponseStatusException.class);verifyNoInteractions(repository);}
 @Test void productionCannotActivateSimulationOwnership(){controller=new SupplierInventoryController(repository,workspace,new LocalIntegrationSafety(false));assertThatThrownBy(()->controller.scope(session,actor,true)).isInstanceOf(ResponseStatusException.class);verifyNoInteractions(repository);}
 @Test void missingStoreIsConflict(){session.removeAttribute(AccountSelectionController.STORE_ID);assertThatThrownBy(()->controller.scope(session,actor,false)).isInstanceOf(ResponseStatusException.class);}
 @Test void staleOriginCannotUploadIntoAnotherSelectedStore(){var file=new org.springframework.mock.web.MockMultipartFile("file","stock.xlsx","application/octet-stream",new byte[]{1});assertThatThrownBy(()->controller.upload("Template",50,2,file,UUID.randomUUID(),store,session,actor)).isInstanceOf(ResponseStatusException.class);verifyNoInteractions(repository);}

}
