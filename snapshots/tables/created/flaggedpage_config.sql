CREATE TABLE `flaggedpage_config` (
  `fpc_page_id` int(10) unsigned NOT NULL,
  `fpc_override` tinyint(1) NOT NULL,
  `fpc_level` varbinary(60) DEFAULT NULL,
  `fpc_expiry` varbinary(14) NOT NULL,
  PRIMARY KEY (`fpc_page_id`),
  KEY `fpc_expiry` (`fpc_expiry`)
) ENGINE=InnoDB DEFAULT CHARSET=binary;
