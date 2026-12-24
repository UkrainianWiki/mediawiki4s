CREATE TABLE `flaggedrevs` (
  `fr_rev_id` int(10) unsigned NOT NULL,
  `fr_rev_timestamp` binary(14) NOT NULL,
  `fr_page_id` int(10) unsigned NOT NULL,
  `fr_user` int(10) unsigned NOT NULL,
  `fr_timestamp` binary(14) NOT NULL,
  `fr_quality` tinyint(1) NOT NULL DEFAULT 0,
  `fr_tags` mediumblob NOT NULL,
  `fr_flags` tinyblob NOT NULL,
  PRIMARY KEY (`fr_rev_id`),
  KEY `fr_user` (`fr_user`),
  KEY `fr_page_rev` (`fr_page_id`,`fr_rev_id`),
  KEY `fr_page_time` (`fr_page_id`,`fr_rev_timestamp`),
  KEY `fr_page_qal_rev` (`fr_page_id`,`fr_quality`,`fr_rev_id`),
  KEY `fr_page_qal_time` (`fr_page_id`,`fr_quality`,`fr_rev_timestamp`)
) ENGINE=InnoDB DEFAULT CHARSET=binary;
