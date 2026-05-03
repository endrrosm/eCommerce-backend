package com.ecommerce.backend.DTO.response;

public class AiSqlExecutionResponse {
    private final boolean success;
    private final String executedSql;
    private final String queryResult;
    private final int rowCount;
    private final String error;

    public AiSqlExecutionResponse(boolean success, String executedSql, String queryResult, int rowCount, String error) {
        this.success = success;
        this.executedSql = executedSql;
        this.queryResult = queryResult;
        this.rowCount = rowCount;
        this.error = error;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getExecutedSql() {
        return executedSql;
    }

    public String getQueryResult() {
        return queryResult;
    }

    public int getRowCount() {
        return rowCount;
    }

    public String getError() {
        return error;
    }
}
