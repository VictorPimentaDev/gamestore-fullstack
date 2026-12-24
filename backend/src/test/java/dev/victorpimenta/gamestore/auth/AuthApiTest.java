package dev.victorpimenta.gamestore.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.victorpimenta.gamestore.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class AuthApiTest extends IntegrationTest {

  private ResultActions postJson(String path, String json) throws Exception {
    return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
  }

  private ResultActions register(String email, String password) throws Exception {
    return postJson(
        "/api/v1/auth/register",
        """
        {"name":"Ada","email":"%s","password":"%s"}
        """
            .formatted(email, password));
  }

  @Test
  void registerReturnsTokenAndNormalizedCustomerWithoutPasswordData() throws Exception {
    register("Ada@Example.COM", PASSWORD)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.accessToken").isNotEmpty())
        .andExpect(jsonPath("$.user.id").isNotEmpty())
        .andExpect(jsonPath("$.user.name").value("Ada"))
        .andExpect(jsonPath("$.user.email").value("ada@example.com"))
        .andExpect(jsonPath("$.user.roles[0]").value("CUSTOMER"))
        .andExpect(content().string(not(org.hamcrest.Matchers.containsStringIgnoringCase("hash"))));

    assertThat(users.findByEmail("ada@example.com").orElseThrow().getPasswordHash())
        .isNotEqualTo(PASSWORD);
  }

  @Test
  void registerCannotEscalateToAdmin() throws Exception {
    postJson(
            "/api/v1/auth/register",
            """
            {"name":"Eve","email":"eve@example.com","password":"%s","role":"ADMIN","roles":["ADMIN"]}
            """
                .formatted(PASSWORD))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.user.roles.length()").value(1))
        .andExpect(jsonPath("$.user.roles[0]").value("CUSTOMER"));
  }

  @Test
  void duplicateEmailIsRejectedCaseInsensitively() throws Exception {
    register("ada@example.com", PASSWORD).andExpect(status().isCreated());
    register("ADA@example.com", PASSWORD)
        .andExpect(status().isConflict())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
  }

  @Test
  void invalidRegistrationReportsEachField() throws Exception {
    postJson("/api/v1/auth/register", "{\"name\":\"\",\"email\":\"nope\",\"password\":\"short\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors.length()").value(3))
        .andExpect(jsonPath("$.errors[?(@.field == 'email')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'password')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'name')]").exists());
  }

  @Test
  void passwordOverBcryptLimitIsAValidationErrorNotAServerError() throws Exception {
    // 37 characters but 74 UTF-8 bytes: passes a length-in-chars check, overflows bcrypt.
    register("ada@example.com", "ç".repeat(37))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("password"));
  }

  @Test
  void malformedJsonIsABadRequestWithProblemBody() throws Exception {
    postJson("/api/v1/auth/login", "{not json")
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  @Test
  void loginAcceptsAnyEmailCaseAndRejectsBadCredentialsIdentically() throws Exception {
    register("ada@example.com", PASSWORD).andExpect(status().isCreated());

    postJson(
            "/api/v1/auth/login",
            "{\"email\":\"ADA@example.com\",\"password\":\"%s\"}".formatted(PASSWORD))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accessToken").isNotEmpty())
        .andExpect(jsonPath("$.user.email").value("ada@example.com"));

    String wrongPassword =
        postJson(
                "/api/v1/auth/login",
                "{\"email\":\"ada@example.com\",\"password\":\"wrong-password-here\"}")
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String unknownUser =
        postJson(
                "/api/v1/auth/login",
                "{\"email\":\"nobody@example.com\",\"password\":\"wrong-password-here\"}")
            .andExpect(status().isUnauthorized())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(unknownUser).isEqualTo(wrongPassword);
  }

  @Test
  void meReturnsTheAuthenticatedUser() throws Exception {
    String token = customerToken("ada@example.com");
    mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(token)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.email").value("ada@example.com"))
        .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"));
  }
}
