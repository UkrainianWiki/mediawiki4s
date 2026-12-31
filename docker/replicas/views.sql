-- Written by scripts/replica-views.py from snapshots/replicas/; do not edit.
-- {db} stands for a wiki's database.
USE `{db}`;

CREATE VIEW `{db}_p`.`page` AS
SELECT * FROM `page`;

CREATE VIEW `{db}_p`.`redirect` AS
SELECT * FROM `redirect`;

CREATE VIEW `{db}_p`.`user_groups` AS
SELECT * FROM `user_groups`;

CREATE VIEW `{db}_p`.`categorylinks` AS
SELECT * FROM `categorylinks`;

CREATE VIEW `{db}_p`.`templatelinks` AS
SELECT * FROM `templatelinks`;

CREATE VIEW `{db}_p`.`linktarget` AS
select lt_id, lt_namespace, lt_title
FROM `linktarget`
WHERE exists( select 1 from templatelinks where tl_target_id = lt_id ) or exists( select 1 from pagelinks where pl_target_id = lt_id ) or exists( select 1 from categorylinks where cl_target_id = lt_id ) or exists( select 1 from existencelinks where exl_target_id = lt_id ) or exists( select 1 from imagelinks where il_target_id = lt_id );

CREATE VIEW `{db}_p`.`revision` AS
select rev_id, rev_page, if(rev_deleted&2, null, rev_comment_id) as rev_comment_id, if(rev_deleted&4, null, rev_actor) as rev_actor, rev_timestamp, rev_minor_edit, rev_deleted, if(rev_deleted&1, null, rev_len) as rev_len, rev_parent_id
FROM `revision`;

CREATE VIEW `{db}_p`.`revision_userindex` AS
select rev_id, rev_page, if(rev_deleted&2, null, rev_comment_id) as rev_comment_id, rev_actor, rev_timestamp, rev_minor_edit, rev_deleted, if(rev_deleted&1, null, rev_len) as rev_len, rev_parent_id
FROM `revision`
WHERE (rev_deleted&4)=0;

CREATE VIEW `{db}_p`.`actor` AS
select actor_id, actor_user, actor_name
FROM `actor`
WHERE exists( select 1 from user where user_id = actor_user ) AND not exists( select 1 from block join block_target on bt_id=bl_target where bl_deleted=1 AND bt_user=actor_user ) OR exists( select 1 from archive where ar_actor = actor_id AND ar_deleted&4 = 0 ) OR exists( select 1 from block where bl_by_actor = actor_id AND bl_deleted=0 ) OR exists( select 1 from image where img_actor = actor_id ) OR exists( select 1 from oldimage where oi_actor = actor_id AND oi_deleted&4 = 0 ) OR exists( select 1 from filearchive where fa_actor = actor_id AND fa_deleted&4 = 0 ) OR exists( select 1 from recentchanges where rc_actor = actor_id AND rc_deleted&4 = 0 ) OR exists( select 1 from logging where log_actor = actor_id AND log_deleted&4 = 0 AND log_type IN ('abusefilter', 'abusefilterblockeddomainhit', 'articlefeedbackv5', 'block', 'campus', 'close', 'contentmodel', 'course', 'create', 'delete', 'eparticle', 'gather', 'gblblock', 'gblrename', 'gblrights', 'globalauth', 'growthexperiments', 'gwtoolset', 'import', 'institution', 'instructor', 'interwiki', 'liquidthreads', 'lock', 'managetags', 'massmessage', 'merge', 'moodbar', 'move', 'mwoauthconsumer', 'newsletter', 'newusers', 'notifytranslators', 'online', 'pagelang', 'pagetranslation', 'pagetriage-copyvio', 'pagetriage-curation', 'pagetriage-deletion', 'patrol', 'protect', 'renameuser', 'review', 'rights', 'spamblacklist', 'stable', 'student', 'tag', 'thanks', 'timedmediahandler', 'translationreview', 'upload', 'usermerge') ) OR exists( select 1 from revision WHERE rev_actor = actor_id AND rev_deleted&4 = 0 );

CREATE VIEW `{db}_p`.`actor_revision` AS
select actor_id, actor_user, actor_name
FROM `actor`
WHERE exists( select 1 from revision WHERE rev_actor = actor_id AND rev_deleted&4 = 0 );

CREATE VIEW `{db}_p`.`comment` AS
select comment_id, comment_hash, comment_text, comment_data
FROM `comment`
WHERE exists( select 1 from image where img_description_id = comment_id ) OR exists( select 1 from filearchive where fa_deleted_reason_id = comment_id ) OR exists( select 1 from filearchive where fa_description_id = comment_id AND fa_deleted&2 = 0 ) OR exists( select 1 from block where bl_reason_id = comment_id and bl_deleted = 0 ) OR exists( select 1 from oldimage where oi_description_id = comment_id AND oi_deleted&2 = 0 ) OR exists( select 1 from protected_titles where pt_reason_id = comment_id ) OR exists( select 1 from recentchanges where rc_comment_id = comment_id AND rc_deleted&2 = 0 ) OR exists( select 1 from revision where rev_comment_id = comment_id AND rev_deleted&2 = 0 ) OR exists( select 1 from logging where log_comment_id = comment_id AND log_deleted&2 = 0 AND log_type IN ('abusefilter', 'abusefilterblockeddomainhit', 'articlefeedbackv5', 'block', 'campus', 'close', 'contentmodel', 'course', 'create', 'delete', 'eparticle', 'gather', 'gblblock', 'gblrename', 'gblrights', 'globalauth', 'growthexperiments', 'gwtoolset', 'import', 'institution', 'instructor', 'interwiki', 'liquidthreads', 'lock', 'managetags', 'massmessage', 'merge', 'moodbar', 'move', 'mwoauthconsumer', 'newsletter', 'newusers', 'notifytranslators', 'online', 'pagelang', 'pagetranslation', 'pagetriage-copyvio', 'pagetriage-curation', 'pagetriage-deletion', 'patrol', 'protect', 'renameuser', 'review', 'rights', 'spamblacklist', 'stable', 'student', 'tag', 'thanks', 'timedmediahandler', 'translationreview', 'upload', 'usermerge') );

CREATE VIEW `{db}_p`.`comment_revision` AS
select comment_id, comment_hash, comment_text, comment_data
FROM `comment`
WHERE exists( select 1 from revision where rev_comment_id = comment_id AND rev_deleted&2 = 0 );

CREATE VIEW `{db}_p`.`change_tag` AS
select ct_id, ct_rc_id, ct_log_id, ct_rev_id, ct_params, ct_tag_id
FROM `change_tag`, `change_tag_def`
WHERE ct_tag_id = ctd_id AND ctd_name NOT LIKE 'mw-private-%';

CREATE VIEW `{db}_p`.`change_tag_def` AS
select ctd_id, ctd_name, ctd_user_defined, ctd_count
FROM `change_tag_def`
WHERE ctd_name NOT LIKE 'mw-private-%';

CREATE VIEW `{db}_p`.`user` AS
select user_id, user_name, user_real_name, NULL as user_password, NULL as user_newpassword, NULL as user_email, NULL as user_touched, NULL as user_token, NULL as user_email_authenticated, NULL as user_email_token, NULL as user_email_token_expires, user_registration, NULL as user_newpass_time, user_editcount, NULL as user_password_expires, user_is_temp
FROM `user`
WHERE not exists( select 1 from block join block_target on bl_target=bt_id where bl_deleted=1 AND bt_user=user_id);

CREATE VIEW `{db}_p`.`file` AS
select file_id, file_name, file_latest, file_type, file_deleted
FROM `file`
WHERE file_deleted&2 = 0;

CREATE VIEW `{db}_p`.`filerevision` AS
select fr_id, fr_file, fr_size, fr_width, fr_height, fr_metadata, fr_bits, if(fr_deleted&2,0,fr_description_id) as fr_description_id, if(fr_deleted&4,null,fr_actor) as fr_actor, fr_timestamp, fr_sha1, fr_archive_name, fr_deleted
FROM `filerevision`;

CREATE VIEW `{db}_p`.`filetypes` AS
SELECT * FROM `filetypes`;

CREATE VIEW `{db}_p`.`page_props` AS
SELECT * FROM `page_props`;

CREATE VIEW `{db}_p`.`page_assessments` AS
SELECT * FROM `page_assessments`;

CREATE VIEW `{db}_p`.`page_assessments_projects` AS
SELECT * FROM `page_assessments_projects`;
