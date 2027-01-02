package com.esun.shop.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public class ApiResponse<T> {
    @Schema(description = "是否成功", example = "true")
    private boolean success;
    @Schema(description = "結果說明；失敗時可直接顯示給使用者", example = "success")
    private String message;
    @Schema(description = "機器可讀的錯誤代碼，多數錯誤為 null")
    private String code;
    @Schema(description = "回應資料；失敗時為 null")
    private T data;

    public ApiResponse() {
    }

    public ApiResponse(boolean success, String message, T data) {
        this.success = success;
        this.message = message;
        this.data = data;
    }

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, "success", data);
    }

    public static <T> ApiResponse<T> fail(String message) {
        return new ApiResponse<>(false, message, null);
    }

    public static <T> ApiResponse<T> fail(String code, String message) {
        ApiResponse<T> response = fail(message);
        response.code = code;
        return response;
    }

    public String getCode() { return code; }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }
}
