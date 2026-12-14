package com.marketing.businessapi.settings;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.auth.AdministratorAccess;
import com.marketing.businessapi.knowledge.KnowledgeAccess;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="SETTINGS_TEST_MYSQL",matches="true")
class SettingsIT {
    @Test void settingsAndPermissions() {
        var ds=new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
        new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx->{
            tx.setRollbackOnly();
            var db=new JdbcTemplate(ds);
            var json=new ObjectMapper();
            String id=UUID.randomUUID().toString(),root=UUID.randomUUID().toString();
            var admins=new AdministratorAccess(root);
            ReflectionTestUtils.setField(admins,"db",db);
            var knowledge=new KnowledgeAccess("","",admins);
            var admin=new AdminSettings(db,admins,knowledge,"http://127.0.0.1:1","");
            var api=new SettingsController(db,admins,json);
            var encoder=new BCryptPasswordEncoder();
            String password="Aa1!"+UUID.randomUUID();
            for (String u:new String[]{id,root})
                db.update("INSERT INTO users(user_id,account,account_type,password_hash,terms_accepted_at,privacy_accepted_at) VALUES(?,?,'USERNAME',?,NOW(),NOW())",u,u,encoder.encode(password));
            String hash=UUID.randomUUID().toString();
            for (String h:new String[]{hash,UUID.randomUUID().toString()})
                db.update("INSERT INTO auth_sessions(session_id,user_id,token_hash,expires_at) VALUES(?,?,?,DATE_ADD(NOW(),INTERVAL 1 DAY))",UUID.randomUUID().toString(),id,h);
            api.profile(id,new SettingsController.Profile("昵称",""));
            api.preferences(id,json.createObjectNode().put("theme","dark").put("administrator",true));
            try {
                var profile=api.get(id);
                assertEquals("昵称",profile.get("nickname"));
                assertEquals(false,profile.get("administrator"));
                assertEquals("dark",json.valueToTree(profile.get("preferences")).path("theme").asText());
                assertEquals("",api.get(root).get("nickname"));
            } catch(Exception e){throw new AssertionError(e);}
            assertThrows(ResponseStatusException.class,()->admin.users(id));
            assertThrows(ResponseStatusException.class,()->admin.services(id));
            assertThrows(ResponseStatusException.class,()->admin.update(root,root,new AdminSettings.Rights(false,false,false,false)));
            assertTrue(admin.users(root).size()>=2);
            assertEquals(false,admin.services(root).get("healthy"));
            api.storage();
            var changed=new SettingsController.Password(password,"Zz8!"+UUID.randomUUID());
            api.password(id,hash,changed);
            assertThrows(ResponseStatusException.class,()->api.password(id,hash,changed));
            assertEquals(1,api.sessions(id,hash).stream().filter(s->"当前会话".equals(s.get("state"))).count());
            assertEquals(0,api.revoke(id,hash));
            admin.update(root,id,new AdminSettings.Rights(true,false,true,false));
            assertTrue(knowledge.viewer(id).canReview());
            assertFalse(knowledge.viewer(id).canPublish());
            admin.update(root,id,new AdminSettings.Rights(true,true,false,false));
            assertTrue(admins.includes(id));
            admin.update(root,id,new AdminSettings.Rights(false,false,false,false));
            assertFalse(admins.includes(id));
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM auth_sessions WHERE user_id=? AND revoked_at IS NULL",Integer.class,id));
        });
    }
}
