CREATE TABLE `imagelinks` (
  `il_from` int(8) unsigned NOT NULL DEFAULT 0,
  `il_from_namespace` int(11) NOT NULL DEFAULT 0,
  `il_target_id` bigint(20) unsigned NOT NULL,
  PRIMARY KEY (`il_from`,`il_target_id`),
  KEY `il_target_id` (`il_target_id`,`il_from`),
  KEY `il_backlinks_namespace_target_id` (`il_from_namespace`,`il_target_id`,`il_from`)
) ENGINE=InnoDB DEFAULT CHARSET=binary;
