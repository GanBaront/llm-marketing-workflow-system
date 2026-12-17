package com.marketing.businessapi.organization;

import com.marketing.businessapi.organization.OrganizationAccess.Membership;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class OrganizationAccessTest {
    private final Membership owner = actor("OWNER", null);
    private final Membership manager = actor("ADMIN", null);
    private final Membership supervisor = actor("ADMIN", "design");
    private final Membership staff = actor("MEMBER", "design");

    @Test void noSelfPromotionOrPeerDelegation() {
        deny(() -> owner.checkChange("same","same",owner,null,Set.of("MEMBER")));
        deny(() -> staff.checkChange("one","two",staff,"design",Set.of("CREATOR")));
        deny(() -> manager.checkChange("one","two",manager,null,Set.of("CREATOR")));
        deny(() -> manager.checkChange("one","two",owner,null,Set.of("MEMBER")));
        deny(() -> manager.checkChange("one","two",staff,null,Set.of("ADMIN")));
        owner.checkChange("one","two",staff,"design",Set.of("ADMIN"));
    }

    @Test void departmentBoundaryWorksInBothDirections() {
        supervisor.checkChange("one","two",staff,"design",Set.of("CREATOR","REVIEWER"));
        deny(() -> supervisor.checkChange("one","two",staff,null,Set.of("CREATOR")));
        deny(() -> supervisor.checkChange("one","two",staff,"sales",Set.of("OPERATOR")));
        deny(() -> supervisor.checkChange("one","two",actor("MEMBER","sales"),"design",Set.of("MEMBER")));
        deny(() -> supervisor.checkDepartment(null));
    }

    @Test void ownershipRequiresSeparateTransferAndReservedRolesCannotBeCombined() {
        for (Set<String> roles : java.util.List.of(Set.of("OWNER"), Set.of("ADMIN","CREATOR"),
                Set.of("MEMBER","CATALOG"), Set.of("PLATFORM"), Set.<String>of()))
            assertThrows(ResponseStatusException.class, () -> owner.checkChange("one","two",staff,null,roles));
    }

    private static Membership actor(String role, String department) {
        return new Membership("组织",department,Set.of(role));
    }
    private static void deny(Runnable action) {
        assertEquals(403,assertThrows(ResponseStatusException.class,action::run).getStatusCode().value());
    }
}
