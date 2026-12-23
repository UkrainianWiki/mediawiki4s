CREATE TABLE `externallinks` (
  `el_id` int(10) unsigned NOT NULL AUTO_INCREMENT,
  `el_from` int(8) unsigned NOT NULL DEFAULT 0,
  `el_to_domain_index` varbinary(255) NOT NULL DEFAULT '',
  `el_to_path` blob DEFAULT NULL,
  PRIMARY KEY (`el_id`),
  KEY `el_to_domain_index_to_path` (`el_to_domain_index`,`el_to_path`(60)),
  KEY `el_from` (`el_from`)
) ENGINE=InnoDB AUTO_INCREMENT=51650013 DEFAULT CHARSET=binary;
