-- Runs one test of a suite of MediaWiki's own and answers with a token, for every parser alike. The
-- token comes in two halves and is given the other way round, so a page that is given back unread
-- does not have it. Arguments: the module, the number of the test, the halves, and the tags whose
-- marks the tests of mw.text ask for.
local p = {}

-- What MediaWiki's own tests are given by PHP before a module of theirs is read.
local function prepare( args )
	mw.makeProtectedEnvFuncsForTest = mw.makeProtectedEnvFuncs
	-- The number of the first page of the wiki.
	if mw.title then mw.title.testPageId = 1 end
	if mw.text then
		mw.text.stripTest = { nowiki = args[5], general = args[6], ppnowiki = args[7] }
	end
	if mw.html then mw.html.stripMarkers = { nowiki = args[5] } end
end

local function read( args )
	prepare( args )
	return pcall( require, 'Module:' .. args[1] )
end

local function token( args )
	return args[4] .. args[3]
end

-- How many tests a module has.
function p.count( frame )
	local loaded, tests = read( frame.args )
	return loaded and tests.count or 'did not load: ' .. tostring( tests )
end

-- Whether a module can be read at all.
function p.load( frame )
	local loaded, tests = read( frame.args )
	return loaded and token( frame.args ) or 'did not load: ' .. tostring( tests )
end

function p.run( frame )
	local loaded, tests = read( frame.args )
	if not loaded then return 'did not load: ' .. tostring( tests ) end
	local n = tonumber( frame.args[2] )
	local _, name, expected = tests.provide( n )
	local got = tests.run( n )
	if got == expected then return token( frame.args ) end
	return 'failed: ' .. tostring( name ) .. '\nexpected: ' .. tostring( expected )
		.. '\ngot: ' .. tostring( got )
end

-- A file of Lua's own tests, which throws where it fails. It calls two functions that no wiki has:
-- what it prints is no part of a test, and memory is not measured.
function p.file( frame )
	print = function() end
	collectgarbage = function() return 0 end
	local passed, message = pcall( require, 'Module:' .. frame.args[1] )
	if passed then return token( frame.args ) end
	return 'failed: ' .. tostring( message )
end

return p
