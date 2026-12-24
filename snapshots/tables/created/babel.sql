CREATE TABLE `babel` (
  `babel_user` int(10) unsigned NOT NULL,
  `babel_lang` varbinary(35) NOT NULL,
  `babel_level` varbinary(2) NOT NULL,
  PRIMARY KEY (`babel_user`,`babel_lang`),
  KEY `babel_lang_level` (`babel_lang`,`babel_level`)
) ENGINE=InnoDB DEFAULT CHARSET=binary;
