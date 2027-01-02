package com.esun.shop.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class RegisterRequest {
    @NotBlank(message = "Email 不可為空")
    @Email(message = "Email 格式不正確")
    @Schema(description = "登入用 Email，不可重複", example = "buyer@example.com")
    private String email;

    @NotBlank(message = "密碼不可為空")
    @Size(min = 8, message = "密碼長度至少需 8 碼")
    @Schema(description = "密碼，至少 8 碼", example = "correct-horse-battery")
    private String password;

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
