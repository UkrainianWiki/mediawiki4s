-- What require( 'ustring' ) gives. Scribunto has a library of that name written in Lua, from which
-- mw.ustring.lua makes mw.ustring. Here all functions are the host's, so a module gets those of
-- mw.ustring, and mw.ustring.lua itself the ones that are string's.
local ustring = {}
local known = mw and mw.ustring or { byte = string.byte, format = string.format, rep = string.rep }
for name, value in pairs( known ) do
	ustring[name] = value
end
return ustring
