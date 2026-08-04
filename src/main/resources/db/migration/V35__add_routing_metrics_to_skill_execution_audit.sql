-- 路由可观测指标：不覆盖已有字段，全部新增列
ALTER TABLE skill_execution_audit ADD COLUMN route_stage TEXT DEFAULT '';
ALTER TABLE skill_execution_audit ADD COLUMN expected_input_matched INTEGER NOT NULL DEFAULT 0;
ALTER TABLE skill_execution_audit ADD COLUMN rule_matched INTEGER NOT NULL DEFAULT 0;
ALTER TABLE skill_execution_audit ADD COLUMN model_called INTEGER NOT NULL DEFAULT 0;
ALTER TABLE skill_execution_audit ADD COLUMN model_name TEXT;
ALTER TABLE skill_execution_audit ADD COLUMN model_latency_ms INTEGER;
ALTER TABLE skill_execution_audit ADD COLUMN total_latency_ms INTEGER NOT NULL DEFAULT 0;
ALTER TABLE skill_execution_audit ADD COLUMN input_tokens INTEGER;
ALTER TABLE skill_execution_audit ADD COLUMN output_tokens INTEGER;
ALTER TABLE skill_execution_audit ADD COLUMN fallback_target TEXT DEFAULT '';
ALTER TABLE skill_execution_audit ADD COLUMN fallback_reason TEXT DEFAULT '';
ALTER TABLE skill_execution_audit ADD COLUMN clarification_required INTEGER NOT NULL DEFAULT 0;
ALTER TABLE skill_execution_audit ADD COLUMN route_candidate_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE skill_execution_audit ADD COLUMN final_route_source TEXT DEFAULT '';
ALTER TABLE skill_execution_audit ADD COLUMN runtime_enabled INTEGER NOT NULL DEFAULT 1;
ALTER TABLE skill_execution_audit ADD COLUMN response_status TEXT DEFAULT '';
