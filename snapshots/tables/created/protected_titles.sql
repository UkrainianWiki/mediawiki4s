CREATE TABLE `protected_titles` (
  `pt_namespace` int(11) NOT NULL DEFAULT 0,
  `pt_title` varbinary(255) NOT NULL DEFAULT '',
  `pt_user` int(10) unsigned NOT NULL DEFAULT 0,
  `pt_reason_id` bigint(20) unsigned NOT NULL,
  `pt_timestamp` binary(14) NOT NULL,
  `pt_expiry` varbinary(14) NOT NULL,
  `pt_create_perm` varbinary(60) NOT NULL DEFAULT '',
  PRIMARY KEY (`pt_namespace`,`pt_title`),
  KEY `pt_timestamp` (`pt_timestamp`)
) ENGINE=InnoDB DEFAULT CHARSET=binary;
