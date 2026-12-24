CREATE TABLE `flaggedrevs_statistics` (
  `frs_timestamp` binary(14) NOT NULL,
  `frs_stat_key` varbinary(255) NOT NULL,
  `frs_stat_val` bigint(20) NOT NULL,
  PRIMARY KEY (`frs_stat_key`,`frs_timestamp`),
  KEY `frs_timestamp` (`frs_timestamp`)
) ENGINE=InnoDB DEFAULT CHARSET=binary;
