-- Remembers where the last Walk To is heading, for the blinking square that
-- ViewpointFarWalk's Java part draws in the view. Forgotten as soon as that walk
-- leaves the action queue: arrived, cancelled, or replaced by moving.

ViewpointFarWalk = ViewpointFarWalk or {}

local function forget()
    ViewpointFarWalk.dest = nil
end

local function wrapCreate()
    if not ISWalkToCursor or ISWalkToCursor.create == ViewpointFarWalk.create then return end
    local create = ISWalkToCursor.create
    ViewpointFarWalk.create = function(self, ...)
        local result = create(self, ...)
        local queue = ISTimedActionQueue.queues[self.character]
        local action = queue and queue.queue[#queue.queue]
        if action and action.Type == "ISWalkToTimedAction" and action.location then
            local sq = action.location
            ViewpointFarWalk.dest = { x = sq:getX(), y = sq:getY(), z = sq:getZ(), action = action }
        end
        return result
    end
    ISWalkToCursor.create = ViewpointFarWalk.create
end

-- PZ 42.23 replaced the OnDoTileBuilding2 event with OnDoTileBuilding_Keyboard (fired
-- every frame for the build cursor at the mouse's tile). Viewpoint 0.1.7.2 still relies
-- on the old one: its Java places every build cursor, Walk To included, by firing
-- OnDoTileBuilding2, and its Lua start() errors on Events.OnDoTileBuilding2.Remove
-- because the event is gone. So in the view the cursor was never checked at the aimed
-- square (always red) and clicks did nothing. Until Viewpoint catches up: bring the
-- event back (before Viewpoint's start() runs at OnGameStart), and in the view skip the
-- game's own call for the mouse's tile, as Viewpoint did with the old event.
if Events and not Events.OnDoTileBuilding2 and Events.OnDoTileBuilding_Keyboard then
    LuaEventManager.AddEvent("OnDoTileBuilding2")
    ViewpointFarWalk.restoredEvent = true
end

local function viewOn()
    return Viewpoint and Viewpoint.Loot and Viewpoint.Loot.viewOn()
end

local function onlyByView()
    if not ViewpointFarWalk.restoredEvent or not DoTileBuilding or ViewpointFarWalk.byKeyboard then return end
    local event = Events.OnDoTileBuilding_Keyboard
    local game = DoTileBuilding
    ViewpointFarWalk.byKeyboard = function(...)
        if viewOn() then return end
        return game(...)
    end
    event.Remove(game)
    event.Add(ViewpointFarWalk.byKeyboard)
    print("[ViewpointFarWalk] PZ 42.23 build event bridged for Viewpoint: OnDoTileBuilding2 restored,"
        .. " the game's own mouse-tile call skipped while the view is on")
end

local function tick()
    local dest = ViewpointFarWalk.dest
    if dest and not ISTimedActionQueue.hasAction(dest.action) then forget() end
end

Events.OnGameStart.Add(wrapCreate)
Events.OnGameStart.Add(onlyByView)
Events.OnTick.Add(tick)
Events.OnPlayerDeath.Add(forget)
