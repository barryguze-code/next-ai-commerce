package com.nextaicommerce.platform.supplierinventory;
import org.junit.jupiter.api.Test;import static org.assertj.core.api.Assertions.*;import java.time.*;
class SupplierPublicationPolicyTest{
 @Test void defaultsAreSimulatedAndLocalCanNeverActivateLive(){assertThat(new SupplierPublicationPolicy(false,"DRY_RUN",false,false,"").live()).isFalse();assertThatThrownBy(()->new SupplierPublicationPolicy(true,"LIVE",true,false,Instant.now().minusSeconds(1).toString())).isInstanceOf(IllegalStateException.class);assertThatThrownBy(()->new SupplierPublicationPolicy(true,"LIVE",false,true,Instant.now().minusSeconds(1).toString())).isInstanceOf(IllegalStateException.class);assertThatThrownBy(()->new SupplierPublicationPolicy(true,"LIVE",false,false,"")).isInstanceOf(IllegalStateException.class);}
 @Test void activationOnlyPermitsNewEventsWithoutAccountSpecificCode(){var at=Instant.now().minusSeconds(60);var p=new SupplierPublicationPolicy(true,"LIVE",false,false,at.toString());assertThat(p.newEvent(at.minusSeconds(1))).isFalse();assertThat(p.newEvent(at)).isTrue();assertThat(p.newEvent(null)).isFalse();}
}
