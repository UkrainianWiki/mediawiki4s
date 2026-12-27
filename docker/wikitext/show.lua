local type, tostring, select, pcall = type, tostring, select, pcall
local function text(v)
  local kind = type(v)
  if kind == 'table' or kind == 'function' then return kind end
  if kind == 'string' then return 'string:' .. v end
  return kind .. ':' .. tostring(v)
end
local function pack(...)
  local all = {}
  for i = 1, select('#', ...) do all[i] = text((select(i, ...))) end
  return all
end
return pack(pcall((...)))
