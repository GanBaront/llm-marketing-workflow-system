package com.marketing.businessapi.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 仅在已迁移的隔离库运行。真实登录会话、完整 MVC 鉴权链和事务回滚，不提交生成任务。 */
@EnabledIfEnvironmentVariable(named="ORGANIZATION_TEST_MYSQL",matches="true")
@SpringBootTest(properties={"app.auth.bootstrap-account=","app.auth.bootstrap-password=",
        "app.auth.session-enabled=true","ai-orchestrator.base-url=http://127.0.0.1:1"})
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Transactional
class WorkspacesHttpIT {
    private static final String ROOT = "/api/v1";
    private static final String ORGS = ROOT + "/organizations";
    private static final String PRODUCTS = ROOT + "/management/products";
    private static final String TASKS = ROOT + "/generation-tasks";
    private static final String ASSETS = ROOT + "/materials";
    private static final String PERSONAL = "personal";
    private static final String HEADER = "X-Workspace-Id";
    @TempDir static Path storage;
    @DynamicPropertySource static void configure(DynamicPropertyRegistry registry) {
        registry.add("app.storage-dir", storage::toString);
    }

    @Autowired MockMvc http;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;

    private record User(String id, Cookie cookie) {}
    private User owner, colleague;
    private String teamA, teamB;

    @BeforeEach void start() throws Exception {
        owner = login();
        colleague = login();
        teamA = createOrg(owner,"设计室 A");
        teamB = createOrg(colleague,"工作室 B");
        join(teamA,owner,colleague);
    }

    @Test void cookieReflectsPromotionDemotionAndRevocationAndCannotElevateAcrossTeams() throws Exception {
        http.perform(get(ORGS)).andExpect(status().isUnauthorized());
        request(owner,teamB,get(ORGS+"/manage"),403);
        request(owner,teamA,get(ROOT+"/settings/admin/users"),403);
        request(owner,PERSONAL,get(ROOT+"/reviews"),403);
        request(colleague,teamB,get(ORGS+"/manage"),200);
        request(colleague,teamA,get(ORGS+"/manage"),403);
        request(colleague,teamA,post(TASKS),403);
        request(colleague,teamA,post(ROOT+"/creative-projects"),403);
        json(colleague,teamA,post(ORGS+"/invites"),Map.of("days",1,"maxUses",3),403);
        json(colleague,teamA,put(ORGS+"/members/"+colleague.id()),Map.of("roles",List.of("ADMIN")),403);
        assign("ADMIN");
        request(colleague,teamA,get(ORGS+"/manage"),200);
        request(colleague,teamA,get(ROOT+"/settings/admin/users"),403);
        assign("MEMBER");
        request(colleague,teamA,get(ORGS+"/manage"),403);
        request(colleague,teamA,get(ASSETS),200);
        request(owner,teamA,delete(ORGS+"/members/"+colleague.id()),204);
        request(colleague,teamA,get(ASSETS),403);
        request(colleague,teamA,get(ROOT+"/workspace"),403);
        request(colleague,teamB,get(ORGS+"/manage"),200);
        request(colleague,PERSONAL,get(ASSETS),200);
    }

    @Test void ownerAndPlatformPermissionsDoNotCrossWorkspaceBoundaries() throws Exception {
        String product = product(owner,teamA,"A 专属商品");
        String facts = ROOT+"/products/"+product+"/facts";
        String fact = json(owner,teamA,post(facts),Map.of("name","产地","value","杭州"),201).get("id").asText();
        String personal = product(owner,PERSONAL,"个人商品");
        String orgProduct = product(colleague,teamB,"B 专属商品");
        request(colleague,teamA,get(facts),200);
        request(colleague,teamA,put(PRODUCTS+"/"+product),403);
        request(colleague,teamB,get(facts),404);
        json(colleague,teamB,put(PRODUCTS+"/"+product),Map.of("name","越权修改"),404);
        json(colleague,teamB,post(facts),Map.of("name","外部","value","外部"),404);
        json(colleague,teamB,patch(ROOT+"/product-facts/"+fact+"/confirmation"),Map.of("confirmed",false),404);
        request(owner,teamA,get(ROOT+"/products/"+personal+"/facts"),404);
        request(owner,PERSONAL,get(facts),404);
        request(colleague,PERSONAL,get(ROOT+"/products/"+personal+"/facts"),404);
        request(colleague,teamA,get(ROOT+"/products/"+orgProduct+"/facts"),404);
        db.update("INSERT INTO user_settings(user_id,administrator) VALUES(?,1)",owner.id());
        request(owner,PERSONAL,get(ROOT+"/settings/admin/users"),200);
        request(owner,teamB,get(PRODUCTS),403);
        request(owner,teamA,get(ROOT+"/products/"+orgProduct+"/facts"),404);
        assertEquals("A 专属商品",db.queryForObject("SELECT name FROM products WHERE product_id=?",String.class,product));
        request(owner,teamA,get(PRODUCTS),200).andExpect(jsonPath("$.total").value(1));
    }

    @Test void directFileUrlAndMetadataRespectMembershipWorkspaceAndOwnership() throws Exception {
        byte[] bytes = Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");
        var file = new MockMultipartFile("file","image.gif","image/gif",bytes);
        var upload = request(owner,teamA,multipart(ASSETS).file(file).param("name","组织素材"),201);
        var result = read(upload);
        String asset = ASSETS+"/"+result.get("assetId").asText();
        String url = result.get("fileUrl").asText();
        request(colleague,teamA,get(url),200).andExpect(content().bytes(bytes));
        http.perform(get(url).cookie(colleague.cookie()).param("workspaceId",teamA))
                .andExpect(status().isOk()).andExpect(content().bytes(bytes));
        request(colleague,teamB,get(url).param("workspaceId",teamA),404);
        request(colleague,teamB,get(ASSETS),200).andExpect(jsonPath("$.total").value(0));
        request(owner,PERSONAL,get(url),404);
        request(colleague,teamB,delete(asset),404);
        var edit = Map.of("name","改名","tags","[]","status","ACTIVE");
        json(colleague,teamB,put(asset),edit,404);
        json(colleague,teamA,put(asset),edit,403);
        assign("CREATOR");
        json(colleague,teamA,put(asset),edit,403);
        request(owner,teamA,delete(ORGS+"/members/"+colleague.id()),204);
        http.perform(get(url).cookie(colleague.cookie()).param("workspaceId",teamA))
                .andExpect(status().isForbidden());
        request(owner,teamA,get(url),200).andExpect(content().bytes(bytes));
    }

    @Test void tasksRejectReadRetryAndDeletionOutsideOwnerScope() throws Exception {
        String product = product(owner,teamA,"专属商品");
        String task = task(product,owner);
        String url = TASKS+"/"+task;
        request(owner,teamA,get(url),200);
        request(owner,PERSONAL,get(url),404);
        request(colleague,teamB,get(url),404);
        request(colleague,teamB,get(url+"/deletion-preview"),404);
        request(colleague,teamB,post(url+"/retry-images"),404);
        request(colleague,teamB,delete(url),404);
        request(colleague,teamA,get(url),403);
        assign("CREATOR");
        request(colleague,teamA,get(url),404);
        request(colleague,teamA,delete(url),404);
        request(colleague,teamA,get(TASKS),200).andExpect(jsonPath("$.total").value(0));
        request(owner,teamA,get(TASKS),200).andExpect(jsonPath("$.total").value(1));
        request(owner,teamA,get(url),200);
    }

    @Test void campaignsCannotBeCreatedWithForeignProductsOrEditedFromAnotherSpace() throws Exception {
        String product = product(owner,teamA,"关联商品");
        String endpoint = ROOT+"/campaigns";
        var payload = Map.of("productId",product,"name","组织活动","objective","推广","targetAudience","成人",
                "channels",List.of("微信"),"theme","冬季营销","copyTone","WARM");
        json(colleague,teamB,post(endpoint),payload,400);
        json(colleague,teamA,post(endpoint),payload,403);
        assign("OPERATOR");
        String key = json(colleague,teamA,post(endpoint),payload,201).get("id").asText();
        request(colleague,teamA,get(endpoint+"/"+key),200);
        request(colleague,teamB,get(endpoint),200).andExpect(jsonPath("$.total").value(0));
        request(colleague,teamB,get(endpoint+"/"+key),404);
        json(colleague,teamB,put(endpoint+"/"+key),payload,404);
        request(colleague,PERSONAL,get(endpoint+"/"+key),404);
    }

    @Test void workflowsAreBoundToTheSpaceEvenForTheSameAccount() throws Exception {
        String endpoint = ROOT+"/creative-projects";
        String key = json(owner,teamA,post(endpoint),Map.of("name","A 画布"),201).get("id").asText();
        String project = endpoint+"/"+key;
        String foreign = product(colleague,teamB,"外部商品");
        var badBoard = Map.of("revision",0,"board",Map.of("nodes",List.of(),"productId",foreign));
        json(owner,teamA,put(project),badBoard,404);
        request(owner,PERSONAL,get(project),404);
        request(owner,PERSONAL,delete(project),404);
        request(colleague,teamB,get(project),404);
        request(colleague,teamB,delete(project),404);
        request(colleague,teamA,get(project),403);
        assign("CREATOR");
        request(colleague,teamA,get(project),404);
        request(colleague,teamA,delete(project),404);
        assign("REVIEWER");
        request(colleague,teamA,get(project),200).andExpect(jsonPath("$.editable").value(false));
        request(colleague,teamA,delete(project),403);
        request(owner,teamA,get(project),200).andExpect(jsonPath("$.revision").value(0));
    }

    @Test void knowledgeApprovalIsTeamOnlyAndCrossWorkspaceEditsAreRejected() throws Exception {
        String endpoint = ROOT+"/knowledge";
        var draft = Map.of("title","促销指引","body","正文");
        var article = Map.of("requestId",UUID.randomUUID(),"category","fresh","draft",draft);
        String key = json(owner,teamA,post(endpoint),article,200).at("/article/id").asText();
        String version = endpoint+"/"+key+"/versions/1";
        String actions = version+"/actions";
        request(owner,PERSONAL,get(endpoint+"/"+key),404);
        request(colleague,teamB,get(endpoint+"/"+key),404);
        json(colleague,teamB,post(endpoint),article,404);
        json(colleague,teamB,put(version),Map.of("revision",1,"draft",draft),404);
        json(colleague,teamB,post(actions),Map.of("revision",1,"action","SUBMIT"),404);
        json(colleague,teamA,post(actions),Map.of("revision",1,"action","SUBMIT"),403);
        json(owner,teamA,post(actions),Map.of("revision",1,"action","PUBLISH"),409);
        json(owner,teamA,post(actions),Map.of("revision",1,"action","SUBMIT"),200);
        json(owner,teamA,post(actions),Map.of("revision",2,"action","APPROVE"),403);
        assign("REVIEWER");
        json(colleague,teamA,post(actions),Map.of("revision",2,"action","APPROVE"),200);
        json(colleague,teamA,post(actions),Map.of("revision",3,"action","PUBLISH"),403);
        json(owner,teamA,post(actions),Map.of("revision",3,"action","PUBLISH"),200);
        var solo = Map.of("requestId",UUID.randomUUID(),"category","fresh","draft",draft);
        String soloKey = json(owner,PERSONAL,post(endpoint),solo,200).at("/article/id").asText();
        var published = json(owner,PERSONAL,post(endpoint+"/"+soloKey+"/versions/1/actions"),
                Map.of("revision",1,"action","PUBLISH"),200);
        assertEquals("PUBLISHED",published.at("/article/status").asText());
    }

    @Test void reviewAndPublicationEnforceSeparationOfDutiesAndLockBothViews() throws Exception {
        String product=product(owner,teamA,"文案审核商品");
        String task=task(product,owner);
        String candidate=UUID.randomUUID().toString();
        db.update("INSERT INTO generation_candidates(candidate_id,task_id,hashtags) VALUES(?,?,JSON_ARRAY())",candidate,task);
        String review=ROOT+"/reviews/"+candidate;
        var body=Map.of("status","APPROVED","comment","已核对");
        request(owner,teamA,get(ROOT+"/workspace"),200).andExpect(jsonPath("$.userId").value(owner.id()));
        json(owner,teamA,put(review),body,403);
        assign("OPERATOR");
        json(colleague,teamA,put(review),body,403);
        request(colleague,teamA,post(review+"/publish"),409);
        request(colleague,teamA,get(ROOT+"/reviews"),403);
        assign("REVIEWER");
        json(colleague,teamB,put(review),body,404);
        json(colleague,teamA,put(review),body,200);
        request(colleague,teamA,post(review+"/publish"),403);
        assign("OPERATOR");
        request(colleague,teamA,get(ROOT+"/reviews").param("status","APPROVED").param("taskId",task),200)
                .andExpect(jsonPath("$.total").value(1));
        request(colleague,teamA,post(review+"/publish"),200);
        request(colleague,teamA,post(review+"/publish"),409);
        request(owner,teamA,get(TASKS+"/"+task),200).andExpect(jsonPath("$.editable").value(false))
                .andExpect(jsonPath("$.result.candidates[0].published").value(true));
        request(owner,teamA,get(TASKS),200).andExpect(jsonPath("$.items[0].editable").value(false));
        request(owner,teamA,delete(TASKS+"/"+task),409);
        request(owner,PERSONAL,post(review+"/publish"),404);
    }

    @Test void personalImagePublicationSkipsReviewAndCannotBeRepeated() throws Exception {
        byte[] bytes=Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");
        var file=new MockMultipartFile("file","image.gif","image/gif",bytes);
        var result=read(request(owner,PERSONAL,multipart(ASSETS).file(file).param("name","个人素材"),201));
        String id=result.get("assetId").asText();
        String endpoint=ROOT+"/reviews/images/"+id+"/publish";
        request(colleague,PERSONAL,post(endpoint),404);
        request(owner,PERSONAL,post(endpoint),200);
        request(owner,PERSONAL,post(endpoint),409);
        request(owner,PERSONAL,get(ASSETS),200).andExpect(jsonPath("$.items[0].published").value(true))
                .andExpect(jsonPath("$.items[0].editable").value(false));
        request(owner,PERSONAL,delete(ASSETS+"/"+id),404);
    }

    private String task(String product, User creator) {
        String key = "gen_"+UUID.randomUUID();
        db.update("""
                INSERT INTO generation_tasks(task_id,product_id,space_id,creator_id,mode,copy_tone,image_ratio,status,progress)
                VALUES(?,?,?,?,'TEXT_ONLY','WARM','SQUARE_1_1','SUCCEEDED',100)
                """,key,product,"o:"+teamA,creator.id());
        return key;
    }

    private User login() throws Exception {
        String id = "usr_"+UUID.randomUUID();
        String username = id.substring(0,24);
        String password = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        String answer = Integer.toString(new java.security.SecureRandom().nextInt(1000,10000));
        db.update("""
                INSERT INTO users(user_id,account,account_type,password_hash,terms_accepted_at,privacy_accepted_at)
                VALUES(?,?,'USERNAME',?,NOW(),NOW())
                """,id,username,new BCryptPasswordEncoder(4).encode(password));
        db.update("""
                INSERT INTO auth_captcha_challenges(captcha_id,requester_hash,answer_hash,expires_at)
                VALUES(?,SHA2(?,256),SHA2(?,256),DATE_ADD(NOW(),INTERVAL 1 MINUTE))
                """,challenge,id,answer);
        var response = http.perform(post(ROOT+"/auth/login").secure(true).contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("account",username,"password",password,"captchaId",challenge,"captchaAnswer",answer))))
                .andExpect(status().isOk()).andReturn().getResponse();
        Cookie cookie = response.getCookie("MCP_SESSION");
        assertNotNull(cookie);
        return new User(id,cookie);
    }

    private String createOrg(User user,String name) throws Exception {
        return json(user,PERSONAL,post(ORGS),Map.of("name",name),200).get("id").asText();
    }

    private void join(String team, User inviter, User guest) throws Exception {
        var code = json(inviter,team,post(ORGS+"/invites"),Map.of("days",1,"maxUses",1),200).get("code").asText();
        var invite = Map.of("code",code,"roles",List.of("ADMIN"));
        json(guest,PERSONAL,post(ORGS+"/preview"),invite,200);
        var result = json(guest,PERSONAL,post(ORGS+"/join"),invite,200);
        assertEquals(List.of("MEMBER"),json.convertValue(result.get("roles"),List.class));
    }

    private void assign(String... roles) throws Exception {
        json(owner,teamA,put(ORGS+"/members/"+colleague.id()),Map.of("roles",roles),204);
    }

    private String product(User user,String team,String name) throws Exception {
        return json(user,team,post(PRODUCTS),Map.of("name",name),201).get("id").asText();
    }

    private String body(Object value) throws Exception { return json.writeValueAsString(value); }
    private JsonNode read(ResultActions response) throws Exception {
        return json.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }
    private JsonNode json(User user,String team,MockHttpServletRequestBuilder req,Object payload,int status) throws Exception {
        return read(request(user,team,req.contentType(MediaType.APPLICATION_JSON).content(body(payload)),status));
    }
    private ResultActions request(User user,String team,MockHttpServletRequestBuilder req,int expected) throws Exception {
        return http.perform(req.secure(true).cookie(user.cookie()).header(HEADER,team)).andExpect(status().is(expected));
    }
}
