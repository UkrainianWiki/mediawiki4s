-- The made-up rows of the local replicas, loaded into the wikis' own tables on both servers before
-- setup.sh takes from each what it does not have. Accounts, ids and dates are synthetic.
SET SESSION time_zone = '+00:00';

USE ukwiki;

INSERT INTO page (page_id, page_namespace, page_title, page_is_redirect, page_is_new, page_random,
  page_touched, page_links_updated, page_latest, page_len, page_content_model, page_lang) VALUES
  (101, 0, 'Приклад_сторінки', 0, 0, 0.25, '20260101000000', '20260102030405', 7001, 120, 'wikitext', 'uk'),
  (102, 0, 'Example\'s_\\_page', 0, 1, 0.5, '20260101000000', NULL, 7002, 10, NULL, NULL),
  (103, 1, 'Приклад_сторінки', 1, 0, 0.75, '20260101000000', NULL, 0, 0, NULL, NULL),
  (104, 0, 'Приклад_з_\'лапками\'_і_\\_50%', 0, 0, 0.125, '20260101000000', NULL, 7004, 40, NULL, NULL);

-- A fragment as long as its column is cut without regard to characters: here within the last one.
INSERT INTO redirect (rd_from, rd_namespace, rd_title, rd_interwiki, rd_fragment) VALUES
  (103, 0, 'Приклад_сторінки', NULL, X'D09FD1');

INSERT INTO user (user_id, user_name, user_password, user_newpassword, user_email, user_touched,
  user_registration, user_editcount, user_is_temp) VALUES
  (1001, 'ExampleUser', '', '', '', '20260101000000', '20250102030405', 12, 0),
  (1002, '~2026-1', '', '', '', '20260101000000', '20260102030405', NULL, 1),
  (1003, 'ExampleHidden', '', '', '', '20260101000000', '20260102030405', 3, 0);

-- One group without an end, one that ends late and one whose time is over.
INSERT INTO user_groups (ug_user, ug_group, ug_expiry) VALUES
  (1001, 'sysop', NULL),
  (1001, 'example', '99990101000000'),
  (1001, 'bot', '20260101000000');

-- A block that hides its account, so the view does not show it.
INSERT INTO block_target (bt_id, bt_user, bt_user_text) VALUES (501, 1003, 'ExampleHidden');
INSERT INTO block (bl_id, bl_target, bl_by_actor, bl_reason_id, bl_timestamp, bl_expiry, bl_deleted)
  VALUES (601, 501, 1, 1, '20260102030405', 'infinity', 1);

-- The last account's only revision hides its user, so no view shows it.
INSERT INTO actor (actor_id, actor_user, actor_name) VALUES
  (11, 1001, 'ExampleUser'),
  (12, 1002, '~2026-1'),
  (13, 1003, 'ExampleHidden'),
  (14, NULL, '192.0.2.1'),
  (15, NULL, 'w>Example'),
  (16, 1004, 'ExampleSuppressed');

INSERT INTO comment (comment_id, comment_hash, comment_text) VALUES
  (11, 0, ''),
  (12, 0, '50% готово'),
  (13, 0, '500 готово'),
  (14, 0, '#приклад'),
  (15, 0, 'йод'),
  (16, 0, 'прихований приклад'),
  (17, 0, 'а\\б'),
  (18, 0, 'straße οδος');

-- Page 101 has a merged history: its earliest revision has the highest id. On page 102 one revision
-- each hides its text, its summary and its user, and the last is by the account that a block hides.
-- On page 104 the first is old, without a length or a parent, and the parent of the last is deleted;
-- another was made in the first one's second.
INSERT INTO revision (rev_id, rev_page, rev_comment_id, rev_actor, rev_timestamp, rev_minor_edit,
  rev_deleted, rev_len, rev_parent_id) VALUES
  (7010, 101, 12, 11, '20200102030405', 0, 0, 50, 0),
  (7000, 101, 18, 15, '20250102030405', 0, 0, 100, 0),
  (7001, 101, 14, 14, '20260102030405', 1, 0, 120, 7000),
  (7005, 102, 13, 11, '20260103000000', 0, 1, 10, 0),
  (7006, 102, 16, 12, '20260103000001', 0, 2, 11, 7005),
  (7007, 102, 15, 16, '20260103000002', 0, 4, 12, 7006),
  (7002, 102, 11, 13, '20260103000003', 0, 0, 10, 7007),
  (7003, 104, 11, 11, '20050102030405', 0, 0, NULL, NULL),
  (7008, 104, 17, 11, '20050102030405', 0, 0, 5, 7003),
  (7004, 104, 11, 12, '20260104000000', 0, 0, 40, 6999);

-- One name in two namespaces: a category and a template. A deleted page, 199, still has its links.
INSERT INTO linktarget (lt_id, lt_namespace, lt_title) VALUES
  (311, 14, 'Приклад_з_\'лапками\''),
  (312, 10, 'Приклад_з_\'лапками\''),
  (313, 10, 'Moved_example');
INSERT INTO categorylinks (cl_from, cl_target_id, cl_timestamp, cl_type) VALUES
  (101, 311, '2026-01-02 03:04:05', 'page'),
  (103, 311, '2026-01-02 03:04:05', 'page'),
  (199, 311, '2026-01-02 03:04:05', 'page');
INSERT INTO templatelinks (tl_from, tl_from_namespace, tl_target_id) VALUES
  (102, 0, 312),
  (103, 1, 312),
  (104, 0, 312),
  (199, 0, 312);
-- Page 101 is in the main namespace: the row is as it was before a move.
INSERT INTO templatelinks (tl_from, tl_from_namespace, tl_target_id) VALUES (101, 1, 313);

INSERT INTO archive (ar_namespace, ar_title, ar_comment_id, ar_actor, ar_timestamp, ar_rev_id,
  ar_len, ar_page_id, ar_parent_id) VALUES
  (0, 'Приклад_з_\'лапками\'_і_\\_50%', 11, 11, '20260103000000', 6999, 30, 104, 7003);

-- The view leaves the private tag out, the only one of revision 7003. Revision 6999 is deleted, and
-- MediaWiki keeps the tags of such.
INSERT INTO change_tag_def (ctd_id, ctd_name, ctd_user_defined, ctd_count) VALUES
  (1, 'mw-reverted', 0, 3),
  (2, 'приклад', 1, 1),
  (3, 'mw-private-example', 0, 1);
INSERT INTO change_tag (ct_rev_id, ct_tag_id) VALUES (7001, 1), (7001, 2), (7002, 1), (7003, 3),
  (6999, 1);

-- Of page 101 two projects say something, and it has a property beside its item. Page 102 has no item
-- and no importance, page 104 no class, page 103 is a talk page. A deleted page, 199, still has its
-- rating.
INSERT INTO page_assessments_projects (pap_project_id, pap_project_title, pap_parent_id) VALUES
  (801, 'Приклади', NULL),
  (802, 'Example & Co/One\'s', 801),
  (803, 'Порожній', NULL);
INSERT INTO page_assessments (pa_page_id, pa_project_id, pa_class, pa_importance, pa_page_revision)
  VALUES
  (101, 801, 'B', 'High', 7001),
  (101, 802, 'FA', 'Low', 7001),
  (102, 801, 'Stub', '', 7002),
  (103, 801, 'NA', 'NA', 0),
  (104, 801, NULL, 'Top', 7004),
  (199, 801, 'C', 'Low', 1);
INSERT INTO page_props (pp_page, pp_propname, pp_value, pp_sortkey) VALUES
  (101, 'displaytitle', 'Приклад', NULL),
  (101, 'wikibase_item', 'Q101', NULL),
  (104, 'wikibase_item', 'Q104', NULL);

USE commonswiki;

INSERT INTO page (page_id, page_namespace, page_title, page_is_redirect, page_random, page_touched,
  page_latest, page_len) VALUES
  (201, 6, 'Приклад.jpg', 0, 0.5, '20260101000000', 7101, 30),
  (202, 14, 'Приклади_файлів', 0, 0.5, '20260101000000', 7102, 20),
  (203, 6, 'Приклад_з_\'лапками\'.jpg', 0, 0.5, '20260101000000', 7103, 25);

-- The second target has no link, so the view does not show it.
INSERT INTO linktarget (lt_id, lt_namespace, lt_title) VALUES
  (301, 14, 'Example_files'),
  (302, 14, 'Unused_example'),
  (303, 10, 'Example_box');

INSERT INTO categorylinks (cl_from, cl_target_id, cl_timestamp, cl_type) VALUES
  (201, 301, '2026-01-02 03:04:05', 'file'),
  (202, 301, '2026-01-02 03:04:05', 'subcat');

INSERT INTO templatelinks (tl_from, tl_from_namespace, tl_target_id) VALUES (201, 6, 303);

INSERT INTO filetypes (ft_id, ft_media_type, ft_major_mime, ft_minor_mime) VALUES
  (1, 'BITMAP', 'image', 'jpeg');

INSERT INTO user (user_id, user_name, user_password, user_newpassword, user_email, user_touched,
  user_is_temp) VALUES
  (1101, 'ExampleUploader', '', '', '', '20260101000000', 0),
  (1102, '~2026-2', '', '', '', '20260101000000', 1),
  (1103, 'ExampleReviser', '', '', '', '20260101000000', 0);

INSERT INTO actor (actor_id, actor_user, actor_name) VALUES
  (21, 1101, 'ExampleUploader'),
  (22, 1102, '~2026-2'),
  (23, 1103, 'ExampleReviser');

INSERT INTO comment (comment_id, comment_hash, comment_text) VALUES
  (21, 0, 'перша версія'),
  (22, 0, 'друга версія'),
  (23, 0, 'остання версія');

-- No file has the type 0. File 404 is deleted as a whole.
INSERT INTO file (file_id, file_name, file_latest, file_type, file_deleted) VALUES
  (401, 'Приклад.jpg', 8589934592, 1, 0),
  (402, 'Приклад_з_\'лапками\'.jpg', 502, 1, 0),
  (403, 'Hidden_versions.png', 506, 1, 0),
  (404, 'Deleted_example.jpg', 507, 1, 1),
  (405, 'One_second.oga', 509, 0, 0),
  (406, 'Lost_version.jpg', 510, 1, 0);

-- The view shows a summary of a file's version only when these older tables have it too.
INSERT INTO image (img_name, img_metadata, img_description_id, img_actor, img_timestamp) VALUES
  ('Приклад_з_\'лапками\'.jpg', '', 23, 22, '20260102030406');
INSERT INTO oldimage (oi_name, oi_archive_name, oi_metadata, oi_description_id, oi_actor,
  oi_timestamp) VALUES
  ('Приклад_з_\'лапками\'.jpg', '20260102030405!Приклад_з_\'лапками\'.jpg', '', 21, 21,
    '20250102030405'),
  ('Приклад_з_\'лапками\'.jpg', '20260102030406!Приклад_з_\'лапками\'.jpg', '', 22, 23,
    '20260102030405');

INSERT INTO filerevision (fr_id, fr_file, fr_size, fr_width, fr_height, fr_metadata, fr_bits,
  fr_description_id, fr_actor, fr_timestamp, fr_sha1, fr_deleted) VALUES
  (8589934592, 401, 1000, 640, 480, X'FF00C328', 8, 1, 1, '20260102030405', 'example', 0);

-- The first version of file 402 has the highest id. Of file 403 the first version hides its file,
-- the second everything and the last its summary and its user. File 405 has two of one second.
-- So has file 406, whose old version, with the higher id, lost its archive name and its hash.
INSERT INTO filerevision (fr_id, fr_file, fr_size, fr_width, fr_height, fr_metadata,
  fr_description_id, fr_actor, fr_timestamp, fr_sha1, fr_archive_name, fr_deleted) VALUES
  (503, 402, 1000, 640, 480, '', 21, 21, '20250102030405', 'jt72fo5t4yobf0qugwuczbwj07max7h',
    '20260102030405!Приклад_з_\'лапками\'.jpg', 0),
  (501, 402, 2000, 640, 480, '', 22, 23, '20260102030405', 'jt72fo5t4yobf0qugwuczbwj07max7h',
    '20260102030406!Приклад_з_\'лапками\'.jpg', 0),
  (502, 402, 3000, 640, 480, '', 23, 22, '20260102030406', 'phoiac9h4m842xq45sp7s6u21eteeq1',
    '', 0),
  (504, 403, 10, 1, 1, '', 21, 21, '20260102030405', 'jt72fo5t4yobf0qugwuczbwj07max7h', '', 1),
  (505, 403, 20, 1, 1, '', 21, 21, '20260102030406', 'jt72fo5t4yobf0qugwuczbwj07max7h', '', 7),
  (506, 403, 30, 1, 1, '', 21, 21, '20260102030407', 'jt72fo5t4yobf0qugwuczbwj07max7h', '', 6),
  (507, 404, 10, 1, 1, '', 21, 21, '20260102030405', 'jt72fo5t4yobf0qugwuczbwj07max7h', '', 0),
  (508, 405, 10, 0, 0, '', 21, 21, '20260102030405', '', '', 0),
  (509, 405, 20, 0, 0, '', 21, 21, '20260102030405', '', '', 0),
  (510, 406, 20, 1, 1, '', 21, 21, '20260102030405', 'jt72fo5t4yobf0qugwuczbwj07max7h', '', 0),
  (511, 406, 10, 1, 1, '', 21, 21, '20260102030405', '', '', 0);
