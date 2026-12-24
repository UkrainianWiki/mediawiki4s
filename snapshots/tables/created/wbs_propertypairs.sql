CREATE TABLE `wbs_propertypairs` (
  `row_id` bigint(20) unsigned NOT NULL AUTO_INCREMENT,
  `pid1` int(10) unsigned NOT NULL,
  `qid1` int(10) unsigned DEFAULT NULL,
  `pid2` int(10) unsigned NOT NULL,
  `count` int(10) unsigned NOT NULL,
  `probability` float NOT NULL,
  `context` varbinary(32) NOT NULL,
  PRIMARY KEY (`row_id`),
  KEY `propertypairs_pid1_pid2_qid1_context` (`pid1`,`qid1`,`pid2`,`context`)
) ENGINE=InnoDB AUTO_INCREMENT=101373671 DEFAULT CHARSET=binary ROW_FORMAT=COMPRESSED KEY_BLOCK_SIZE=8;
