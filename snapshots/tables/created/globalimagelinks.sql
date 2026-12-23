CREATE TABLE `globalimagelinks` (
  `gil_wiki` varbinary(32) NOT NULL DEFAULT '',
  `gil_page` int(10) unsigned NOT NULL DEFAULT 0,
  `gil_page_namespace_id` int(11) NOT NULL DEFAULT 0,
  `gil_page_namespace` varbinary(255) NOT NULL DEFAULT '',
  `gil_page_title` varbinary(255) NOT NULL DEFAULT '',
  `gil_to` varbinary(255) NOT NULL DEFAULT '',
  PRIMARY KEY (`gil_to`,`gil_wiki`,`gil_page`),
  KEY `globalimagelinks_wiki` (`gil_wiki`,`gil_page`),
  KEY `globalimagelinks_wiki_nsid_title` (`gil_wiki`,`gil_page_namespace_id`,`gil_page_title`)
) ENGINE=InnoDB DEFAULT CHARSET=binary ROW_FORMAT=COMPRESSED;
