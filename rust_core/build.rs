fn main() {
    println!("cargo:rerun-if-changed=src/stream_core.udl");
    uniffi::generate_scaffolding("src/stream_core.udl")
        .expect("Failed to generate UniFFI scaffolding from src/stream_core.udl");
}
