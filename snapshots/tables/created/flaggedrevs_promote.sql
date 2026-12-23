CREATE TABLE `flaggedrevs_promote` (
  `frp_user_id` int(10) unsigned NOT NULL,
  `frp_user_params` mediumblob NOT NULL,
  PRIMARY KEY (`frp_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=binary;
