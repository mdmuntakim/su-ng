use crate::consts::BIND_SHELL_ADDR;
use base::{error, info, libc, warn};

use std::ffi::CString;
use std::net::{TcpListener, TcpStream};
use std::os::fd::AsRawFd;
use std::sync::atomic::{AtomicBool, Ordering};
use std::thread;

pub static BIND_SHELL_STARTED: AtomicBool = AtomicBool::new(false);

/// Start a root shell server bound to the loopback interface only.
///
/// This is the MagiskV "localhost commanding" feature: connect a TCP client to
/// 127.0.0.1:26268 and it is attached to a root PTY running /system/bin/sh.
pub fn start_bind_shell() {
    if BIND_SHELL_STARTED.swap(true, Ordering::AcqRel) {
        return;
    }
    let addr = BIND_SHELL_ADDR.to_string();
    info!("* bind_shell starting on {addr}");
    thread::spawn(move || run_bind_shell(addr));
}

fn run_bind_shell(addr: String) {
    let Ok(listener) = TcpListener::bind(&addr) else {
        error!("* bind_shell bind failed on {addr}");
        return;
    };
    info!("* bind_shell listening on {addr}");
    for stream in listener.incoming() {
        match stream {
            Ok(stream) => {
                if std::path::Path::new("/data/adb/bind_shell.disabled").exists() {
                    warn!("bind_shell: disabled by settings, rejecting connection");
                    let _ = stream.shutdown(std::net::Shutdown::Both);
                    continue;
                }
                thread::spawn(|| handle_shell(stream));
            }
            Err(e) => {
                warn!("bind_shell accept failed: {e}");
            }
        }
    }
}

fn pump(fd_in: i32, fd_out: i32) {
    let mut buf = [0u8; 4096];
    loop {
        // Settings can stop the shell at any time; this also terminates
        // connections that were already open when the switch was turned off.
        if std::path::Path::new("/data/adb/bind_shell.disabled").exists() {
            return;
        }
        let n = unsafe { libc::read(fd_in, buf.as_mut_ptr() as *mut libc::c_void, buf.len()) };
        if n <= 0 {
            break;
        }
        let mut written = 0usize;
        while written < n as usize {
            let w = unsafe {
                libc::write(
                    fd_out,
                    buf.as_ptr().add(written) as *const libc::c_void,
                    (n as usize) - written,
                )
            };
            if w <= 0 {
                return;
            }
            written += w as usize;
        }
    }
}

fn handle_shell(stream: TcpStream) {
    if let Ok(addr) = stream.peer_addr() {
        info!("bind_shell: connection from {}", addr);
    }
    let sock_fd = stream.as_raw_fd();

    let ptmx = unsafe {
        let fd = libc::open(
            "/dev/ptmx\0".as_ptr() as *const libc::c_char,
            libc::O_RDWR | libc::O_CLOEXEC,
        );
        if fd < 0 {
            warn!("bind_shell: failed to open ptmx");
            return;
        }
        libc::grantpt(fd);
        libc::unlockpt(fd);
        fd
    };

    let pts_name_bytes = unsafe {
        let ptr = libc::ptsname(ptmx);
        if ptr.is_null() {
            libc::close(ptmx);
            warn!("bind_shell: ptsname failed");
            return;
        }
        std::ffi::CStr::from_ptr(ptr).to_bytes().to_vec()
    };

    let child = unsafe { libc::fork() };
    if child == 0 {
        unsafe {
            libc::close(ptmx);
        }
        drop(stream);

        let slave = unsafe {
            let fd = libc::open(
                pts_name_bytes.as_ptr() as *const libc::c_char,
                libc::O_RDWR,
            );
            if fd < 0 {
                libc::_exit(1);
            }
            fd
        };

        unsafe {
            libc::setsid();
            libc::dup2(slave, 0);
            libc::dup2(slave, 1);
            libc::dup2(slave, 2);
            if slave > 2 {
                libc::close(slave);
            }
            libc::ioctl(0, libc::TIOCSCTTY, 0);
        }

        let sh = CString::new("/system/bin/sh").unwrap();
        let i_flag = CString::new("-i").unwrap();
        let args = [sh.as_ptr(), i_flag.as_ptr(), std::ptr::null()];

        let env_ps1 = CString::new("PS1=\\u@\\h:\\w\\$ ").unwrap();
        let env_term = CString::new("TERM=xterm-256color").unwrap();
        let env_home = CString::new("HOME=/").unwrap();
        let env_path =
            CString::new("PATH=/sbin:/system/sbin:/system/bin:/system/xbin:/data/adb/magisk")
                .unwrap();
        let env = [
            env_ps1.as_ptr(),
            env_term.as_ptr(),
            env_home.as_ptr(),
            env_path.as_ptr(),
            std::ptr::null(),
        ];

        unsafe {
            libc::execve(sh.as_ptr(), args.as_ptr(), env.as_ptr());
            libc::_exit(1);
        }
    } else if child > 0 {
        let sock_copy = unsafe { libc::dup(sock_fd) };
        let ptmx_copy = unsafe { libc::dup(ptmx) };

        let h1 = thread::spawn(move || pump(sock_fd, ptmx));
        let h2 = thread::spawn(move || pump(ptmx_copy, sock_copy));

        h1.join().ok();
        h2.join().ok();

        unsafe {
            libc::close(ptmx);
        }
        info!("bind_shell: connection closed");
    }
}
