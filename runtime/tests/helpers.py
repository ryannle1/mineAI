ALL_TOOLS = [
    {"name": "farm.inspect", "target_types": ["field_anchor"]},
    {
        "name": "farm.maintain",
        "target_types": ["field_anchor"],
        "arguments": {"mode": ["harvest_only", "replant_only", "harvest_and_replant"]},
    },
    {"name": "farm.stop", "target_types": []},
]


def make_observation(
    prompt: str = "Harvest this wheat and replant it.",
    objects: list | None = None,
    allowed_tools: list | None = None,
    preferences: dict | None = None,
    frames: list | None = None,
    request_id: str = "req_test",
) -> dict:
    if objects is None:
        objects = [
            {
                "id": "field_a",
                "type": "field_anchor",
                "visible": True,
                "screen_box": [0.31, 0.42, 0.56, 0.71],
                "state": {
                    "crop": "wheat",
                    "mature": 18,
                    "immature": 5,
                    "empty_farmland": 2,
                    "linked_crate": "crate_a",
                },
            },
            {
                "id": "crate_a",
                "type": "agent_crate",
                "visible": False,
                "state": {"wheat_seeds": 32, "free_slots": 20},
            },
        ]
    agent = {
        "id": "agent_01",
        "name": "Milo",
        "personality": "friendly, practical, concise",
        "installed_modules": ["farming_v1"],
    }
    if preferences is not None:
        agent["preferences"] = preferences
    return {
        "request_id": request_id,
        "player_prompt": prompt,
        "frames": frames or [],
        "agent": agent,
        "objects": objects,
        "allowed_tools": ALL_TOOLS if allowed_tools is None else allowed_tools,
    }
