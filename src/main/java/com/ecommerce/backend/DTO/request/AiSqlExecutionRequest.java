package com.ecommerce.backend.DTO.request;

public class AiSqlExecutionRequest {
    private String query;
    private String scope;
    private String scopeSummary;
    private String structuredQuery;
    private String sqlPlan;
    private String executionContext;

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public String getScope() {
        return scope;
    }

    public void setScope(String scope) {
        this.scope = scope;
    }

    public String getScopeSummary() {
        return scopeSummary;
    }

    public void setScopeSummary(String scopeSummary) {
        this.scopeSummary = scopeSummary;
    }

    public String getStructuredQuery() {
        return structuredQuery;
    }

    public void setStructuredQuery(String structuredQuery) {
        this.structuredQuery = structuredQuery;
    }

    public String getSqlPlan() {
        return sqlPlan;
    }

    public void setSqlPlan(String sqlPlan) {
        this.sqlPlan = sqlPlan;
    }

    public String getExecutionContext() {
        return executionContext;
    }

    public void setExecutionContext(String executionContext) {
        this.executionContext = executionContext;
    }
}
