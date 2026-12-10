CREATE INDEX ix_bookmark_manga_user ON bookmark (manga_id, user_id);
CREATE INDEX ix_manga_status_latest ON manga (status, latest_chapter_at, id);
CREATE INDEX ix_manga_status_created ON manga (status, created_at, id);
CREATE INDEX ix_transgroup_status_created ON trans_group (status, created_at, id);
CREATE INDEX ix_creation_req_status_created ON group_creation_request (status, created_at, id);
CREATE INDEX ix_join_req_group_status_created ON group_join_request (transgroup_id, status, created_at);
CREATE INDEX ix_user_created ON user (created_at, id);
CREATE INDEX ix_user_group_status ON user (transgroup_id, status);
