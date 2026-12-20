-- Earlier imports did not retain provider types. Refresh them before computing completion.
ALTER TABLE episodes ADD COLUMN episode_type TEXT
    CHECK (episode_type IN ('regular', 'significant_special', 'insignificant_special'));
GRANT UPDATE (episode_type) ON episodes TO guardian_app;
