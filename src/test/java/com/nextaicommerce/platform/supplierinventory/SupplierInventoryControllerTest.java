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

 @Test void authorizedLiveProductionOperatorCanChooseActualTemplatesAndReachWriteScope(){try(var context=new org.springframework.context.annotation.AnnotationConfigApplicationContext()){context.registerBean(SupplierInventoryRepository.class,()->repository);context.registerBean(WorkspaceAccessRepository.class,()->workspace);context.registerBean(LocalIntegrationSafety.class,()->new LocalIntegrationSafety(false));context.registerBean(SupplierPublicationPolicy.class,()->new SupplierPublicationPolicy(true,"LIVE",false,false,java.time.Instant.now().minusSeconds(60).toString()));context.registerBean(SupplierInventoryController.class);context.refresh();var production=context.getBean(SupplierInventoryController.class);var scope=new SupplierInventoryRepository.Scope(account,store,"ATVPDKIKX0DER");when(repository.view(scope,null)).thenAnswer(i->new LinkedHashMap<>(Map.of("mode","LIVE","shippingTemplates",List.of(Map.of("name","Actual saved template","skuCount",4)))));var result=production.config(null,session,actor);assertThat(((Map<?,?>)result.get("scope")).get("canEdit")).isEqualTo(true);assertThat(production.scope(session,actor,true)).isEqualTo(scope);verify(repository).view(scope,null);verify(repository,never()).upload(any(),anyString(),anyLong(),anyInt(),any(),anyString(),anyString());}}
 private void policy(boolean enabled,String mode){controller=new SupplierInventoryController(repository,workspace,new LocalIntegrationSafety(false));org.springframework.test.util.ReflectionTestUtils.setField(controller,"publicationPolicy",new SupplierPublicationPolicy(enabled,mode,false,false,java.time.Instant.now().minusSeconds(60).toString()));}
 @Test void productionDryRunAndDisabledPoliciesCannotWrite(){for(var enabled:List.of(false,true)){policy(enabled,"DRY_RUN");assertThatThrownBy(()->controller.scope(session,actor,true)).isInstanceOf(ResponseStatusException.class);}policy(false,"LIVE");assertThatThrownBy(()->controller.scope(session,actor,true)).isInstanceOf(ResponseStatusException.class);verifyNoInteractions(repository);}
 @Test void livePolicyDoesNotBypassOperatorStoreOrOriginChecks(){policy(true,"LIVE");when(workspace.canOperateAccount(account,actor.getName())).thenReturn(false);assertThatThrownBy(()->controller.scope(session,actor,true)).isInstanceOf(ResponseStatusException.class);when(workspace.canOperateAccount(account,actor.getName())).thenReturn(true);assertThatThrownBy(()->controller.zero(UUID.randomUUID(),Map.of("originAccount",UUID.randomUUID().toString(),"originStore",store.toString()),session,actor)).isInstanceOf(ResponseStatusException.class);session.setAttribute(AccountSelectionController.STORE_ID,UUID.randomUUID());assertThatThrownBy(()->controller.scope(session,actor,true)).isInstanceOf(ResponseStatusException.class);verifyNoInteractions(repository);}
 @Test void localDryRunConfigurationRemainsAvailableWithoutLiveTransport(){assertThat(controller.scope(session,actor,true).store()).isEqualTo(store);assertThatThrownBy(()->new SupplierPublicationPolicy(true,"LIVE",true,true,java.time.Instant.now().minusSeconds(60).toString())).isInstanceOf(IllegalStateException.class);verifyNoInteractions(repository);}

}
