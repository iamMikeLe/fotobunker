CREATE INDEX `jobs_media_id_idx` ON `jobs` (json_extract(`payload`, '$.mediaId'));
