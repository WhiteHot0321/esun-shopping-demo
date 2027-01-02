package com.esun.shop.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class ResetPasswordRequest {
    @NotBlank(message = "重設權杖不可為空")
    @Schema(description = "重設連結中的一次性權杖，30 分鐘內有效", example = "token-from-the-reset-link")
    private String token;

    @NotBlank(message = "新密碼不可為空")
    @Size(min = 8, message = "密碼長度至少需 8 碼")
    @Schema(description = "新密碼，至少 8 碼", example = "new-correct-horse-battery")
    private String newPassword;

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getNewPassword() {
        return newPassword;
    }

    public void setNewPassword(String newPassword) {
        this.newPassword = newPassword;
    }
}
