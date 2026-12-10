redis.replicate_commands()

local operation = ARGV[1]
local tokenPrefix = ARGV[2] .. 'token:'
local familyPrefix = ARGV[2] .. 'family:'
local userPrefix = ARGV[2] .. 'user:'

local function pruneExpiredFamilies(userKey)
    if redis.call('SCARD', userKey) <= 5 then return end
    for _, existingFamily in ipairs(redis.call('SMEMBERS', userKey)) do
        if redis.call('EXISTS', familyPrefix .. existingFamily) == 0 then
            redis.call('SREM', userKey, existingFamily)
        end
    end
end

local function store(user, family, hash, ttl)
    local tokenKey = tokenPrefix .. hash
    local userKey = userPrefix .. user
    redis.call('HSET', tokenKey, 'userId', user, 'familyId', family)
    redis.call('PEXPIRE', tokenKey, ttl)
    redis.call('SET', familyPrefix .. family, hash, 'PX', ttl)
    pruneExpiredFamilies(userKey)
    redis.call('SADD', userKey, family)
    redis.call('PEXPIRE', userKey, ttl)
end

local function revoke(user, family)
    local familyKey = familyPrefix .. family
    local hash = redis.call('GET', familyKey)
    if hash then redis.call('DEL', tokenPrefix .. hash, familyKey) end
    redis.call('SREM', userPrefix .. user, family)
end

if operation == 'create' then
    store(ARGV[3], ARGV[4], ARGV[5], ARGV[6])
    return 'OK'
end

if operation == 'revoke-user' then
    for _, family in ipairs(redis.call('SMEMBERS', KEYS[1])) do
        revoke(ARGV[3], family)
    end
    return 'OK'
end

local token = redis.call('HMGET', KEYS[1], 'userId', 'familyId', 'usedAtMs', 'usedAt')
if not token[1] or not token[2] then return 'NONE' end
local user, family = token[1], token[2]

if operation == 'revoke' then
    revoke(user, family)
    redis.call('DEL', KEYS[1])
    return 'OK'
end

local currentHash = redis.call('GET', familyPrefix .. family)
if not currentHash then return 'NONE' end
local clock = redis.call('TIME')
local now = tonumber(clock[1]) * 1000 + math.floor(tonumber(clock[2]) / 1000)
local usedAt = tonumber(token[3]) or (token[4] and tonumber(token[4]) * 1000)

if usedAt and currentHash ~= ARGV[3] then
    if now - usedAt <= tonumber(ARGV[6]) then return 'GRACE|' .. user end
    revoke(user, family)
    redis.call('DEL', KEYS[1])
    return 'NONE'
end

if currentHash ~= ARGV[3] then return 'NONE' end
redis.call('HSET', KEYS[1], 'usedAtMs', now)
store(user, family, ARGV[4], ARGV[5])
return 'OK|' .. user
