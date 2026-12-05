#![cfg(test)]

use serde_json::{json, Value};

fn call(path: &str, mut request: Value) -> Value {
    request["db"] = json!(path);
    pocket_core::request(&request).unwrap()
}

fn sync_version(client: &str, server: &str, old_client: bool) {
    for _ in 0..40 {
        let request = call(client, json!({"op":"office_prepare","peer":"fixture"}));
        let ops = serde_json::from_value(request["operations"].clone()).unwrap();
        let mut response =
            pocket_server::exchange(server, request["cursor"].as_i64().unwrap(), ops).unwrap();
        if old_client {
            response["changes"]
                .as_array_mut()
                .unwrap()
                .retain(|v| v["kind"] != "agenda-document" && v["kind"] != "agenda-membership");
        }
        let result = call(client, json!({"op":"office_apply","response":response}));
        if result["again"] != true {
            return;
        }
    }
    panic!("synchronization did not settle");
}
fn sync(client: &str, server: &str) {
    sync_version(client, server, false)
}
fn sync_location_only(client:&str,server:&str){
    for _ in 0..40{
        let request=call(client,json!({"op":"office_prepare","peer":"fixture"}));
        let ops=serde_json::from_value(request["operations"].clone()).unwrap();
        let mut response=pocket_server::exchange(server,request["cursor"].as_i64().unwrap(),ops).unwrap();
        response["changes"].as_array_mut().unwrap().retain(|v|v["kind"]!="agenda-membership");
        let result=call(client,json!({"op":"office_apply","response":response}));if result["again"]!=true{return}
    }
    panic!("synchronization did not settle");
}

fn agenda_parent(client: &str, id: i64) -> String {
    call(client, json!({"op":"system_list"}))
        .as_array()
        .unwrap()
        .iter()
        .find(|item| item["key"] == format!("doc:{id}"))
        .unwrap()["parent"]
        .as_str()
        .unwrap()
        .to_owned()
}

#[test]
fn agenda_location_moves_between_two_devices() {
    let dir = std::env::temp_dir().join(format!("pocket-location-{}", uuid::Uuid::new_v4()));
    std::fs::create_dir(&dir).unwrap();
    let a = dir.join("a.sqlite");
    let b = dir.join("b.sqlite");
    let server = dir.join("server.sqlite");
    let (a, b, server) = (
        a.to_str().unwrap(),
        b.to_str().unwrap(),
        server.to_str().unwrap(),
    );
    for (client, id) in [(a, 101), (b, 202)] {
        call(
            client,
            json!({"op":"save","id":id,"kind":"agenda","title":"Persoonlijk","body":[]}),
        );
    }
    call(
        a,
        json!({"op":"system_save","key":"item:work","kind":"folder","name":"Werk"}),
    );
    call(
        a,
        json!({"op":"system_move","key":"doc:101","parent":"item:work"}),
    );
    call(a, json!({"op":"office_location_capability","enabled":true}));
    sync(a, server);
    sync_version(b, server, true);
    assert_eq!(agenda_parent(b, 202), "");
    call(b, json!({"op":"office_location_capability","enabled":true}));
    sync(b, server);
    let b_items = call(b, json!({"op":"system_list"}));
    let b_folder = b_items
        .as_array()
        .unwrap()
        .iter()
        .find(|item| item["name"] == "Werk")
        .unwrap()["key"]
        .as_str()
        .unwrap();
    assert_eq!(agenda_parent(b, 202), b_folder);
    call(b, json!({"op":"system_move","key":"doc:202","parent":""}));
    sync(b, server);
    sync(a, server);
    assert_eq!(agenda_parent(a, 101), "");
    // A no-op move must not mask a subsequent real move from the other device.
    call(a, json!({"op":"system_move","key":"doc:101","parent":""}));
    call(
        b,
        json!({"op":"system_move","key":"doc:202","parent":b_folder}),
    );
    sync(b, server);
    sync(a, server);
    assert_eq!(agenda_parent(a, 101), "item:work");
    call(a, json!({"op":"system_move","key":"doc:101","parent":""}));
    sync(a, server);
    sync(b, server);
    call(
        a,
        json!({"op":"system_save","key":"item:a","kind":"folder","name":"A"}),
    );
    call(
        b,
        json!({"op":"system_save","key":"item:b","kind":"folder","name":"B"}),
    );
    call(
        a,
        json!({"op":"system_move","key":"doc:101","parent":"item:a"}),
    );
    call(
        b,
        json!({"op":"system_move","key":"doc:202","parent":"item:b"}),
    );
    sync(b, server);
    sync(a, server);
    sync(b, server);
    let b_items = call(b, json!({"op":"system_list"}));
    let a_folder = b_items
        .as_array()
        .unwrap()
        .iter()
        .find(|item| item["name"] == "A")
        .unwrap()["key"]
        .as_str()
        .unwrap();
    assert_eq!(agenda_parent(a, 101), "item:a");
    assert_eq!(agenda_parent(b, 202), a_folder);
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn additional_agenda_and_its_location_remain_distinct_between_devices() {
    let dir = std::env::temp_dir().join(format!("pocket-multi-agenda-{}", uuid::Uuid::new_v4()));
    std::fs::create_dir(&dir).unwrap();
    let a = dir.join("a.sqlite");
    let b = dir.join("b.sqlite");
    let server = dir.join("server.sqlite");
    let (a, b, server) = (
        a.to_str().unwrap(),
        b.to_str().unwrap(),
        server.to_str().unwrap(),
    );
    let secondary_event = "14f6219e-676d-4d88-9e50-8db3f7931587";
    let primary_event = "1aa6357a-556b-4910-b81c-7f6b02fa3788";
    call(
        a,
        json!({"op":"save","id":100,"kind":"agenda","title":"Werkagenda","body":[{"id":secondary_event,"title":"Werkafspraak","date":"2026-11-10","time":""}]}),
    );
    call(
        a,
        json!({"op":"save","id":200,"kind":"agenda","title":"Persoonlijk","body":[{"id":primary_event,"title":"Privéafspraak","date":"2026-11-11","time":""}]}),
    );
    call(
        b,
        json!({"op":"save","id":300,"kind":"agenda","title":"Persoonlijk","body":[]}),
    );
    call(
        a,
        json!({"op":"system_save","key":"item:work","kind":"folder","name":"Werk"}),
    );
    call(
        a,
        json!({"op":"system_move","key":"doc:100","parent":"item:work"}),
    );
    for client in [a, b] {
        call(client, json!({"op":"office_location_capability","enabled":true}));
        call(client, json!({"op":"office_location_membership_capability","enabled":true}));
    }
    sync(a, server);
    sync(b, server);
    let docs = call(b, json!({"op":"list"}));
    let extra = docs
        .as_array()
        .unwrap()
        .iter()
        .find(|d| d["kind"] == "agenda" && d["title"] == "Werkagenda")
        .expect("secondary agenda must be synchronized");
    let extra_id = extra["id"].as_i64().unwrap();
    let items = call(b, json!({"op":"system_list"}));
    let folder = items
        .as_array()
        .unwrap()
        .iter()
        .find(|v| v["name"] == "Werk")
        .unwrap()["key"]
        .as_str()
        .unwrap();
    assert_eq!(agenda_parent(b, extra_id), folder);
    assert!(extra["body"]
        .as_array()
        .unwrap()
        .iter()
        .any(|v| v["id"] == secondary_event));
    let opened=call(b,json!({"op":"office_calendar_view","documentId":extra_id}));
    assert_eq!(opened["documentId"],extra_id);
    assert!(opened["entries"].as_array().unwrap().iter().any(|v|v["id"]==secondary_event));
    assert!(!opened["entries"].as_array().unwrap().iter().any(|v|v["id"]==primary_event));
    let primary = docs
        .as_array()
        .unwrap()
        .iter()
        .find(|d| d["id"] == 300)
        .unwrap();
    assert!(primary["body"]
        .as_array()
        .unwrap()
        .iter()
        .any(|v| v["id"] == primary_event));
    assert!(!primary["body"]
        .as_array()
        .unwrap()
        .iter()
        .any(|v| v["id"] == secondary_event));
    call(b,json!({"op":"system_move","key":format!("doc:{extra_id}"),"parent":""}));
    sync(b,server);sync(a,server);sync(b,server);
    assert_eq!(agenda_parent(a,100),"");
    let after=call(a,json!({"op":"list"}));
    let secondary=after.as_array().unwrap().iter().find(|d|d["id"]==100).unwrap();
    assert!(secondary["body"].as_array().unwrap().iter().any(|v|v["id"]==secondary_event));
    call(a,json!({"op":"system_save","key":"item:local-a","kind":"folder","name":"A-map"}));
    call(b,json!({"op":"system_save","key":"item:local-b","kind":"folder","name":"B-map"}));
    call(a,json!({"op":"system_move","key":"doc:100","parent":"item:local-a"}));
    call(b,json!({"op":"system_move","key":format!("doc:{extra_id}"),"parent":"item:local-b"}));
    sync(b,server);sync(a,server);sync(b,server);
    assert_eq!(agenda_parent(a,100),"item:local-a");
    let items=call(b,json!({"op":"system_list"}));let other=items.as_array().unwrap().iter().find(|v|v["name"]=="A-map").unwrap()["key"].as_str().unwrap();
    assert_eq!(agenda_parent(b,extra_id),other);
    call(b,json!({"op":"agenda_put","documentId":extra_id,"entry":{"id":"event-added-on-b","title":"Nieuwe werkafspraak","date":"2026-11-12","time":""}}));
    sync(b,server);sync(a,server);
    let after=call(a,json!({"op":"get","id":100}));
    assert!(after["body"].as_array().unwrap().iter().any(|v|v["id"]=="event-added-on-b"));
    let primary=call(a,json!({"op":"get","id":200}));
    assert!(!primary["body"].as_array().unwrap().iter().any(|v|v["id"]=="event-added-on-b"));
    call(a,json!({"op":"system_delete","key":"doc:100"}));
    sync(a,server);sync(b,server);
    let docs=call(b,json!({"op":"list"}));
    assert!(!docs.as_array().unwrap().iter().any(|v|v["title"]=="Werkagenda"));
    let primary=docs.as_array().unwrap().iter().find(|v|v["id"]==300).unwrap();
    assert!(!primary["body"].as_array().unwrap().iter().any(|v|v["id"]==secondary_event||v["id"]=="event-added-on-b"));
    // A delayed writer can add an appointment after the deletion was observed.
    // The appointment and its agenda must become visible again, not be orphaned.
    let database=pocket_server::open(server).unwrap();
    let deleted_doc:String=database.query_row("SELECT id FROM entities WHERE kind='agenda-document' AND deleted=1 AND json_extract(payload,'$.title')='Werkagenda'",[],|r|r.get(0)).unwrap();drop(database);
    let late_event="late-secondary-event";
    let event=pocket_server::Change{op_id:uuid::Uuid::new_v4().to_string(),entity_id:late_event.into(),base_revision:0,kind:"agenda-item".into(),payload:json!({"title":"Laat toegevoegd","date":"2026-11-14","time":""}),deleted:false,checkpoint_reason:None};
    let member=pocket_server::Change{op_id:uuid::Uuid::new_v4().to_string(),entity_id:format!("agenda-membership:{late_event}"),base_revision:0,kind:"agenda-membership".into(),payload:json!({"eventId":late_event,"documentId":deleted_doc}),deleted:false,checkpoint_reason:None};
    pocket_server::exchange(server,0,vec![event,member]).unwrap();sync(b,server);sync(a,server);sync(b,server);
    for client in [a,b]{let docs=call(client,json!({"op":"list"}));let restored=docs.as_array().unwrap().iter().find(|v|v["title"]=="Werkagenda").expect("late appointment must restore its agenda");assert!(restored["body"].as_array().unwrap().iter().any(|v|v["id"]==late_event));}
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn deleting_secondary_does_not_erase_a_concurrent_offline_appointment() {
    let dir=std::env::temp_dir().join(format!("pocket-agenda-concurrent-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    call(a,json!({"op":"save","id":100,"kind":"agenda","title":"Werk","body":[]}));
    call(a,json!({"op":"save","id":200,"kind":"agenda","title":"Persoonlijk","body":[]}));
    call(b,json!({"op":"save","id":300,"kind":"agenda","title":"Persoonlijk","body":[]}));
    for client in [a,b]{call(client,json!({"op":"office_location_capability","enabled":true}));call(client,json!({"op":"office_location_membership_capability","enabled":true}));}
    sync(a,server);sync(b,server);
    let docs=call(b,json!({"op":"list"}));let secondary=docs.as_array().unwrap().iter().find(|d|d["title"]=="Werk").unwrap()["id"].as_i64().unwrap();
    call(b,json!({"op":"agenda_put","documentId":secondary,"entry":{"id":"offline-new","title":"Niet verliezen","date":"2026-11-13","time":""}}));
    call(a,json!({"op":"system_delete","key":"doc:100"}));sync(a,server);sync(b,server);sync(b,server);sync(a,server);
    let docs=call(a,json!({"op":"list"}));
    let restored=docs.as_array().unwrap().iter().find(|d|d["title"]=="Werk").expect("agenda with offline change must survive");
    assert!(restored["body"].as_array().unwrap().iter().any(|v|v["id"]=="offline-new"));
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn other_client_can_sync_between_parent_and_appointment_deletions() {
    let dir=std::env::temp_dir().join(format!("pocket-agenda-delete-interleave-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    call(a,json!({"op":"save","id":100,"kind":"agenda","title":"Werk","body":[{"id":"event-delete","title":"Afspraak","date":"2026-11-13","time":""}]}));
    call(a,json!({"op":"save","id":200,"kind":"agenda","title":"Persoonlijk","body":[]}));call(b,json!({"op":"save","id":300,"kind":"agenda","title":"Persoonlijk","body":[]}));
    for client in [a,b]{call(client,json!({"op":"office_location_capability","enabled":true}));call(client,json!({"op":"office_location_membership_capability","enabled":true}));}
    sync(a,server);sync(b,server);
    call(a,json!({"op":"system_delete","key":"doc:100"}));
    let req=call(a,json!({"op":"office_prepare","peer":"fixture"}));
    let ops=serde_json::from_value(req["operations"].clone()).unwrap();
    let response=pocket_server::exchange(server,req["cursor"].as_i64().unwrap(),ops).unwrap();
    call(a,json!({"op":"office_apply","response":response}));
    sync(b,server);sync(a,server);sync(b,server);sync(a,server);sync(b,server);
    for client in [a,b]{let docs=call(client,json!({"op":"list"}));assert!(!docs.as_array().unwrap().iter().any(|d|d["title"]=="Werk"),"ordinary deletion must converge even when another device syncs between batches");}
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn large_agenda_delete_converges_with_interleaved_syncs() {
    let dir=std::env::temp_dir().join(format!("pocket-agenda-large-delete-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    let entries:Vec<Value>=(0..45).map(|n|json!({"id":format!("event-{n}"),"title":format!("Afspraak {n}"),"date":"2026-11-13","time":""})).collect();
    call(a,json!({"op":"save","id":100,"kind":"agenda","title":"Werk","body":entries}));
    call(a,json!({"op":"save","id":200,"kind":"agenda","title":"Persoonlijk","body":[]}));call(b,json!({"op":"save","id":300,"kind":"agenda","title":"Persoonlijk","body":[]}));
    for client in [a,b]{call(client,json!({"op":"office_location_capability","enabled":true}));call(client,json!({"op":"office_location_membership_capability","enabled":true}));}
    sync(a,server);sync(b,server);call(a,json!({"op":"system_delete","key":"doc:100"}));
    for _ in 0..15 {
        let req=call(a,json!({"op":"office_prepare","peer":"fixture"}));let ops=serde_json::from_value(req["operations"].clone()).unwrap();
        let response=pocket_server::exchange(server,req["cursor"].as_i64().unwrap(),ops).unwrap();call(a,json!({"op":"office_apply","response":response}));sync(b,server);
    }
    sync(a,server);sync(b,server);
    for client in [a,b]{let docs=call(client,json!({"op":"list"}));assert!(!docs.as_array().unwrap().iter().any(|d|d["title"]=="Werk"),"large deletion must converge");}
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn move_synced_between_agenda_and_appointment_deletion_preserves_contents() {
    let dir=std::env::temp_dir().join(format!("pocket-agenda-move-interleave-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    call(a,json!({"op":"save","id":100,"kind":"agenda","title":"Werk","body":[{"id":"event-keep","title":"Niet verliezen","date":"2026-11-13","time":""}]}));
    call(a,json!({"op":"save","id":200,"kind":"agenda","title":"Persoonlijk","body":[]}));call(b,json!({"op":"save","id":300,"kind":"agenda","title":"Persoonlijk","body":[]}));
    for client in [a,b]{call(client,json!({"op":"office_location_capability","enabled":true}));call(client,json!({"op":"office_location_membership_capability","enabled":true}));}
    sync(a,server);sync(b,server);
    let docs=call(b,json!({"op":"list"}));let secondary=docs.as_array().unwrap().iter().find(|d|d["title"]=="Werk").unwrap()["id"].as_i64().unwrap();
    call(b,json!({"op":"system_save","key":"item:offline","kind":"folder","name":"Offline"}));call(b,json!({"op":"system_move","key":format!("doc:{secondary}"),"parent":"item:offline"}));
    call(a,json!({"op":"system_delete","key":"doc:100"}));
    let req=call(a,json!({"op":"office_prepare","peer":"fixture"}));let ops=serde_json::from_value(req["operations"].clone()).unwrap();let response=pocket_server::exchange(server,req["cursor"].as_i64().unwrap(),ops).unwrap();call(a,json!({"op":"office_apply","response":response}));
    sync(b,server);sync(a,server);sync(b,server);sync(a,server);sync(b,server);
    for client in [a,b]{let docs=call(client,json!({"op":"list"}));assert!(docs.as_array().unwrap().iter().filter(|d|d["kind"]=="agenda").flat_map(|d|d["body"].as_array().unwrap().iter()).any(|e|e["title"].as_str().is_some_and(|t|t.starts_with("Niet verliezen"))),"appointment must remain recoverable");}
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn concurrent_move_and_delete_preserve_existing_secondary_appointments(){
    let dir=std::env::temp_dir().join(format!("pocket-agenda-move-delete-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    call(a,json!({"op":"save","id":100,"kind":"agenda","title":"Werk","body":[{"id":"preserve-event","title":"Niet verliezen","date":"2026-11-13","time":""}]}));
    call(a,json!({"op":"save","id":200,"kind":"agenda","title":"Persoonlijk","body":[]}));call(b,json!({"op":"save","id":300,"kind":"agenda","title":"Persoonlijk","body":[]}));
    for client in [a,b]{call(client,json!({"op":"office_location_capability","enabled":true}));call(client,json!({"op":"office_location_membership_capability","enabled":true}));}
    sync(a,server);sync(b,server);
    let docs=call(b,json!({"op":"list"}));let secondary=docs.as_array().unwrap().iter().find(|d|d["title"]=="Werk").unwrap()["id"].as_i64().unwrap();
    call(b,json!({"op":"system_save","key":"item:offline","kind":"folder","name":"Offline"}));call(b,json!({"op":"system_move","key":format!("doc:{secondary}"),"parent":"item:offline"}));
    call(a,json!({"op":"system_delete","key":"doc:100"}));sync(a,server);sync(b,server);sync(a,server);sync(b,server);
    for client in [a,b]{let docs=call(client,json!({"op":"list"}));assert!(docs.as_array().unwrap().iter().filter(|d|d["kind"]=="agenda").flat_map(|d|d["body"].as_array().unwrap().iter()).any(|e|e["title"].as_str().is_some_and(|t|t.starts_with("Niet verliezen"))),"appointment must remain recoverable");}
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn concurrent_move_synced_before_delete_preserves_secondary_appointments(){
    let dir=std::env::temp_dir().join(format!("pocket-agenda-move-delete-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    call(a,json!({"op":"save","id":100,"kind":"agenda","title":"Werk","body":[{"id":"preserve-event","title":"Niet verliezen","date":"2026-11-13","time":""}]}));
    call(a,json!({"op":"save","id":200,"kind":"agenda","title":"Persoonlijk","body":[]}));call(b,json!({"op":"save","id":300,"kind":"agenda","title":"Persoonlijk","body":[]}));
    for client in [a,b]{call(client,json!({"op":"office_location_capability","enabled":true}));call(client,json!({"op":"office_location_membership_capability","enabled":true}));}
    sync(a,server);sync(b,server);
    let docs=call(b,json!({"op":"list"}));let secondary=docs.as_array().unwrap().iter().find(|d|d["title"]=="Werk").unwrap()["id"].as_i64().unwrap();
    call(b,json!({"op":"system_save","key":"item:offline","kind":"folder","name":"Offline"}));call(b,json!({"op":"system_move","key":format!("doc:{secondary}"),"parent":"item:offline"}));
    call(a,json!({"op":"system_delete","key":"doc:100"}));sync(b,server);sync(a,server);sync(b,server);sync(a,server);sync(b,server);
    for client in [a,b]{let docs=call(client,json!({"op":"list"}));assert!(docs.as_array().unwrap().iter().filter(|d|d["kind"]=="agenda").flat_map(|d|d["body"].as_array().unwrap().iter()).any(|e|e["title"].as_str().is_some_and(|t|t.starts_with("Niet verliezen"))),"appointment must remain recoverable");}
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn upgrade_from_location_only_client_splits_secondary_events_without_loss(){
    let dir=std::env::temp_dir().join(format!("pocket-agenda-upgrade-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    call(a,json!({"op":"save","id":100,"kind":"agenda","title":"Werk","body":[{"id":"work-event","title":"Werk","date":"2026-11-10","time":""}]}));
    call(a,json!({"op":"save","id":200,"kind":"agenda","title":"Persoonlijk","body":[{"id":"private-event","title":"Privé","date":"2026-11-11","time":""}]}));
    call(b,json!({"op":"save","id":300,"kind":"agenda","title":"Persoonlijk","body":[]}));
    for client in [a,b]{call(client,json!({"op":"office_location_capability","enabled":true}));}
    call(a,json!({"op":"office_location_membership_capability","enabled":true}));sync(a,server);sync_location_only(b,server);
    let before=call(b,json!({"op":"get","id":300}));assert_eq!(before["body"].as_array().unwrap().len(),2);
    call(b,json!({"op":"office_location_membership_capability","enabled":true}));sync(b,server);
    let docs=call(b,json!({"op":"list"}));let docs=docs.as_array().unwrap();let secondary=docs.iter().find(|d|d["title"]=="Werk").unwrap();let primary=docs.iter().find(|d|d["id"]==300).unwrap();
    assert!(secondary["body"].as_array().unwrap().iter().any(|e|e["id"]=="work-event"));
    assert!(!primary["body"].as_array().unwrap().iter().any(|e|e["id"]=="work-event"));
    assert!(primary["body"].as_array().unwrap().iter().any(|e|e["id"]=="private-event"));
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn simultaneous_legacy_migration_keeps_appointments_and_is_resolvable(){
    let dir=std::env::temp_dir().join(format!("pocket-agenda-dual-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    for(client,secondary,primary) in [(a,100,200),(b,300,400)]{
        call(client,json!({"op":"save","id":secondary,"kind":"agenda","title":"Werk","body":[{"id":"same-event","title":"Werkafspraak","date":"2026-11-10","time":""}]}));
        call(client,json!({"op":"save","id":primary,"kind":"agenda","title":"Persoonlijk","body":[]}));
        call(client,json!({"op":"office_location_capability","enabled":true}));call(client,json!({"op":"office_location_membership_capability","enabled":true}));
        call(client,json!({"op":"office_apply","response":{"receipts":[],"changes":[],"cursor":0,"hasMore":false}}));
    }
    sync(a,server);sync(b,server);sync(a,server);sync(b,server);
    for client in [a,b]{
        let docs=call(client,json!({"op":"list"}));let work:Vec<_>=docs.as_array().unwrap().iter().filter(|d|d["title"]=="Werk").collect();
        assert_eq!(work.len(),1,"one logical agenda should not duplicate");
        assert!(work[0]["body"].as_array().unwrap().iter().any(|e|e["id"]=="same-event"));
        assert!(call(client,json!({"op":"office_conflicts"})).as_array().unwrap().is_empty(),"membership conflict must not be left without a resolution");
    }
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn simultaneous_migration_merges_shared_agenda_with_distinct_offline_events(){
    let dir=std::env::temp_dir().join(format!("pocket-agenda-dual-edits-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    for(client,secondary,primary,extra) in [(a,100,200,"a-extra"),(b,300,400,"b-extra")]{
        call(client,json!({"op":"save","id":secondary,"kind":"agenda","title":"Werk","body":[{"id":"same-event","title":"Gedeeld","date":"2026-11-10","time":""},{"id":extra,"title":extra,"date":"2026-11-11","time":""}]}));
        call(client,json!({"op":"save","id":primary,"kind":"agenda","title":"Persoonlijk","body":[]}));
        call(client,json!({"op":"office_location_capability","enabled":true}));call(client,json!({"op":"office_location_membership_capability","enabled":true}));
        call(client,json!({"op":"office_apply","response":{"receipts":[],"changes":[],"cursor":0,"hasMore":false}}));
    }
    sync(a,server);sync(b,server);sync(a,server);sync(b,server);sync(a,server);
    for client in [a,b]{
        let docs=call(client,json!({"op":"list"}));let work:Vec<_>=docs.as_array().unwrap().iter().filter(|d|d["title"]=="Werk").collect();
        assert_eq!(work.len(),1,"shared legacy agenda must not duplicate");
        let events=work[0]["body"].as_array().unwrap();for id in ["same-event","a-extra","b-extra"]{assert!(events.iter().any(|e|e["id"]==id),"missing {id}");}
        assert!(call(client,json!({"op":"office_conflicts"})).as_array().unwrap().is_empty());
    }
    // A delayed older writer can revive the losing identity; the alias must
    // converge back to one live agenda without touching appointment contents.
    let database=pocket_server::open(server).unwrap();
    let(loser,revision,payload):(String,i64,String)=database.query_row("SELECT id,revision,payload FROM entities WHERE kind='agenda-document' AND deleted=1 AND json_extract(payload,'$.title')='Werk'",[],|r|Ok((r.get(0)?,r.get(1)?,r.get(2)?))).unwrap();drop(database);
    let stale=pocket_server::Change{op_id:uuid::Uuid::new_v4().to_string(),entity_id:loser,base_revision:revision,kind:"agenda-document".into(),payload:serde_json::from_str(&payload).unwrap(),deleted:false,checkpoint_reason:None};
    assert_eq!(pocket_server::exchange(server,0,vec![stale]).unwrap()["receipts"][0]["status"],"accepted");
    sync(a,server);sync(b,server);sync(a,server);sync(b,server);
    let database=pocket_server::open(server).unwrap();let count:i64=database.query_row("SELECT COUNT(*) FROM entities WHERE kind='agenda-document' AND deleted=0 AND json_extract(payload,'$.title')='Werk'",[],|r|r.get(0)).unwrap();drop(database);assert_eq!(count,1);
    for client in [a,b]{let docs=call(client,json!({"op":"list"}));let work:Vec<_>=docs.as_array().unwrap().iter().filter(|d|d["title"]=="Werk").collect();assert_eq!(work.len(),1);let events=work[0]["body"].as_array().unwrap();for id in ["same-event","a-extra","b-extra"]{assert!(events.iter().any(|e|e["id"]==id),"missing {id} after stale write");}}
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn ambiguous_membership_can_be_reviewed_without_discarding_agendas(){
    let dir=std::env::temp_dir().join(format!("pocket-agenda-review-{}",uuid::Uuid::new_v4()));std::fs::create_dir(&dir).unwrap();
    let a=dir.join("a.sqlite");let b=dir.join("b.sqlite");let server=dir.join("server.sqlite");let(a,b,server)=(a.to_str().unwrap(),b.to_str().unwrap(),server.to_str().unwrap());
    for(client,secondary,primary,extra,title) in [(a,100,200,"a-extra","Werk A"),(b,300,400,"b-extra","Werk B")]{
        call(client,json!({"op":"save","id":secondary,"kind":"agenda","title":title,"body":[{"id":"same-event","title":"Gedeeld","date":"2026-11-10","time":""},{"id":extra,"title":extra,"date":"2026-11-11","time":""}]}));
        call(client,json!({"op":"save","id":primary,"kind":"agenda","title":"Persoonlijk","body":[]}));
        call(client,json!({"op":"office_location_capability","enabled":true}));call(client,json!({"op":"office_location_membership_capability","enabled":true}));
        call(client,json!({"op":"office_apply","response":{"receipts":[],"changes":[],"cursor":0,"hasMore":false}}));
    }
    sync(a,server);sync(b,server);
    let conflicts=call(b,json!({"op":"office_conflicts"}));let conflict=conflicts.as_array().unwrap().iter().find(|v|v["kind"]=="agenda-membership").expect("membership conflict must be reviewable");
    assert_eq!(conflict["localAgenda"],"Werk B");assert_eq!(conflict["currentAgenda"],"Werk A");
    call(b,json!({"op":"office_conflict_resolve","id":conflict["id"],"action":"local","revision":conflict["revision"],"current":conflict["current"]}));
    sync(b,server);sync(a,server);
    assert!(call(b,json!({"op":"office_conflicts"})).as_array().unwrap().is_empty());
    let docs=call(b,json!({"op":"list"}));let docs=docs.as_array().unwrap();
    let chosen=docs.iter().find(|d|d["title"]=="Werk B").unwrap();assert!(chosen["body"].as_array().unwrap().iter().any(|e|e["id"]=="same-event"));
    assert!(docs.iter().any(|d|d["title"]=="Werk A"));
    std::fs::remove_dir_all(dir).unwrap();
}
