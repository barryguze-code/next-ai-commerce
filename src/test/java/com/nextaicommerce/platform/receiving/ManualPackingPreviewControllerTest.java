package com.nextaicommerce.platform.receiving;
import java.util.*;import java.math.BigDecimal;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;import static org.mockito.Mockito.*;import org.springframework.mock.web.*;import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;import org.springframework.test.util.ReflectionTestUtils;import com.nextaicommerce.platform.web.WorkspaceAccessRepository;
class ManualPackingPreviewControllerTest {
 @Test void trustedFileHashAndPreviewAreScopedToAccountActorVendorAndCannotBeForged()throws Exception{
  UUID tenant=UUID.randomUUID(),vendor=UUID.randomUUID(),item=UUID.randomUUID();var access=mock(WorkspaceAccessRepository.class);when(access.canOperateAccount(eq(tenant),anyString())).thenReturn(true);
  var manual=mock(ManualPackingLists.class);var preview=mock(ManualPackingPreview.class);var controller=new ReceivingWarehouseController(manual,null,null,access,null);ReflectionTestUtils.setField(controller,"preview",preview);
  var actor=new UsernamePasswordAuthenticationToken("operator","x");var session=new MockHttpSession();session.setAttribute("selectedTenantId",tenant);byte[] bytes="AccountSKU,Quantity\nSKU,2".getBytes();var file=new MockMultipartFile("file","products.csv","text/csv",bytes);
  var row=new ManualPackingPreview.Row(2,"SKU","ACCOUNT_SKU",new BigDecimal("2"),item,"Known","SKU",null,List.of(),List.of());when(preview.preview(eq(tenant),eq(vendor),anyString(),any())).thenReturn(new ManualPackingPreview.Preview(List.of(row),false));
  var response=controller.preview(file,vendor,session,actor);assertEquals(200,response.getStatusCode().value());var body=(Map<?,?>)response.getBody();String token=(String)body.get("previewToken");var lines=List.of(new ManualPackingLists.Line(item,new BigDecimal("2"),"EA",null,null,null,null,2));
  var wrong=new ManualPackingLists.Command(UUID.randomUUID(),vendor,UUID.randomUUID(),null,lines,"forged");assertEquals(400,controller.create(wrong,session,actor).getStatusCode().value());verifyNoInteractions(manual);
  var command=new ManualPackingLists.Command(UUID.randomUUID(),vendor,UUID.randomUUID(),null,lines,token);assertEquals(400,controller.create(command,session,new UsernamePasswordAuthenticationToken("other","x")).getStatusCode().value());verifyNoInteractions(manual);
  controller.create(command,session,actor);verify(preview,never()).validateRows(any(),any(),any(),any());String sha=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));verify(manual).create(tenant,"operator",command,new ManualPackingLists.PreviewSource(sha,List.of(row)));
  var changed=new ManualPackingLists.Command(UUID.randomUUID(),UUID.randomUUID(),command.warehouseId(),null,lines,token);assertEquals(400,controller.create(changed,session,actor).getStatusCode().value());
 }
}
