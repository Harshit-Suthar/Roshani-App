-- Migration 20261221000001_app_remote_config.sql
-- Creates public.app_remote_config table for dynamic remote configuration, maintenance mode, and force update checks.

CREATE TABLE IF NOT EXISTS public.app_remote_config (
    id INT PRIMARY KEY DEFAULT 1,
    min_supported_version_code INT NOT NULL DEFAULT 1,
    latest_version_name TEXT NOT NULL DEFAULT '1.0.0',
    is_maintenance_mode BOOLEAN NOT NULL DEFAULT false,
    is_storage_upload_enabled BOOLEAN NOT NULL DEFAULT true,
    is_assignments_enabled BOOLEAN NOT NULL DEFAULT true,
    force_update_message TEXT NOT NULL DEFAULT 'A required app update is available. Please update to continue using LearnHub.',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_single_row CHECK (id = 1)
);

ALTER TABLE public.app_remote_config ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.app_remote_config FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.app_remote_config TO anon, authenticated;
GRANT ALL ON TABLE public.app_remote_config TO service_role;

DROP POLICY IF EXISTS "app_remote_config_public_select" ON public.app_remote_config;
CREATE POLICY "app_remote_config_public_select"
ON public.app_remote_config FOR SELECT TO anon, authenticated
USING (true);

INSERT INTO public.app_remote_config (id, min_supported_version_code, latest_version_name, is_maintenance_mode, is_storage_upload_enabled, is_assignments_enabled, force_update_message)
VALUES (1, 1, '1.0.0', false, true, true, 'A required app update is available. Please update to continue using LearnHub.')
ON CONFLICT (id) DO NOTHING;
