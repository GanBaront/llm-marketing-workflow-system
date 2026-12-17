package com.marketing.businessapi.workspace;

import org.junit.jupiter.api.Test;
import java.util.Set;
import java.util.concurrent.Executors;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceTest {
    @Test void personalOwnershipNeverImpliesPlatformOrApprovalAccess() {
        var personal = Workspace.personal("u1", false);
        assertTrue(personal.permissions().containsAll(Set.of("create", "catalog.write","knowledge.publish")));
        assertTrue(java.util.Collections.disjoint(personal.permissions(), Set.of("review","knowledge.review","manage","platform")));
        assertNotEquals(personal.key(), Workspace.personal("u2",false).key());
    }

    @Test void multipleRolesAreLocalAndExplicit() {
        var context = Workspace.team("org","test","member",null,Set.of("CREATOR","REVIEWER"),true);
        assertTrue(context.permissions().containsAll(Set.of("create","review","knowledge.review","material.write")));
        assertFalse(context.permissions().contains("manage"));
        assertFalse(context.permissions().contains("publish"));
        var member = Workspace.team("org","test","member",null,Set.of("MEMBER"),false);
        assertEquals(Set.of("material.read","catalog.read","knowledge.read"), member.permissions());
    }

    @Test void workerReusesThreadWithoutInheritingPreviousWorkspace() throws Exception {
        try (var pool = Executors.newSingleThreadExecutor()) {
            Workspace.bind(Workspace.personal("user",false));
            try {
                pool.submit(Workspace.capture(() -> assertEquals("user",Workspace.user()))).get();
                assertNull(pool.submit(Workspace::current).get());
            } finally { Workspace.clear(); }
        }
    }
}
