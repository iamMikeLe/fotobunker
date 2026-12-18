ALTER TABLE `media` ADD `original_sha256` text;--> statement-breakpoint
CREATE INDEX `media_user_id_original_sha256_idx` ON `media` (`user_id`,`original_sha256`);