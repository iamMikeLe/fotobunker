ALTER TABLE "media" ADD COLUMN "original_sha256" text;--> statement-breakpoint
CREATE INDEX "media_user_id_original_sha256_idx" ON "media" USING btree ("user_id","original_sha256");