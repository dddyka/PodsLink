// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.bluetooth.*;
import android.os.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.concurrent.*;

// Only probe the AAP endpoint of the selected, connected headset. Runtime access checks apply.
final class ModeChannel implements AutoCloseable {
  interface Update {
    void show(boolean usable, String message);

    void packet(byte[] frame);
  }

  interface Opener {
    BluetoothSocket open(BluetoothDevice d) throws Exception;
  }

  private final Opener opener;
  final BluetoothDevice pod;
  final Handler main;
  final Update update;
  final ExecutorService reader = Executors.newSingleThreadExecutor();
  final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor();
  volatile BluetoothSocket socket;
  volatile boolean usable, closed, failed;
  volatile int waiting;
  private volatile long commandNumber;
  private volatile long written = -1;
  private long lastRefresh = -10000;
  volatile boolean exchanged, receivedEvent, handshake, retryable;

  private String path = "";
  private final Object writeLock = new Object();

  private final Runnable noEcho =
      () -> {
        if (waiting != 0) {
          waiting = 0;
          report(true, "耳机未确认此次更改，可重试或长按耳机柄");
        }
      };

  ModeChannel(BluetoothDevice pod, Handler main, Update update) {
    this(pod, main, update, HeadsetPort::open);
  }

  ModeChannel(BluetoothDevice pod, Handler main, Update update, Opener opener) {
    this.opener = opener;
    this.pod = pod;
    this.main = main;
    this.update = update;
  }

  private void after(BluetoothSocket session, int delay, byte[] packet) {
    writer.schedule(
        () -> {
          if (!closed && !failed && socket == session)
            try {
              write(packet);
            } catch (IOException ignored) {
            }
        },
        delay,
        TimeUnit.MILLISECONDS);
  }

  private void write(byte[] bytes) throws IOException {
    BluetoothSocket s = socket;
    if (s == null || closed || failed) throw new IOException();
    synchronized (writeLock) {
      OutputStream out = s.getOutputStream();
      out.write(bytes);
      out.flush();
    }
  }

  private synchronized boolean acknowledge(int mode) {
    if (mode != waiting || written != commandNumber) return false;
    waiting = 0;
    main.removeCallbacks(noEcho);
    return true;
  }

  void requestKeys() {
    if (!closed && !failed)
      writer.execute(
          () -> {
            try {
              write(Packets.REQUEST_KEYS);
            } catch (IOException ignored) {
            }
          });
  }

  void start() {
    report(false, "正在建立耳机控制通道…");
    reader.execute(
        () -> {
          boolean built = false, linked = false;
          String error = "";
          if (!closed) {
            BluetoothSocket attempt = null;
            ScheduledFuture<?> deadline = null, retry = null;
            try {
              if (pod.getBondState() != BluetoothDevice.BOND_BONDED)
                throw new IOException("unpaired");
              attempt = opener.open(pod);
              built = true;
              retryable = true;
              socket = attempt;
              if (closed) {
                attempt.close();
                return;
              }
              BluetoothSocket scoped = attempt;
              deadline =
                  writer.schedule(
                      () -> {
                        if (!usable && socket == scoped)
                          try {
                            scoped.close();
                          } catch (IOException ignored) {
                          }
                      },
                      7,
                      TimeUnit.SECONDS);
              attempt.connect();
              linked = true;
              path = "耳机直连";
              report(false, "控制通道已连接，等待耳机应答…");
              write(ListenMode.HELLO);
              after(scoped, 180, ListenMode.FEATURES);
              after(scoped, 350, ListenMode.SUBSCRIBE);
              after(scoped, 620, ListenMode.HOST);
              after(scoped, 850, Packets.REQUEST_KEYS);
              retry =
                  writer.schedule(
                      () -> {
                        if (!closed && socket == scoped && !receivedEvent)
                          try {
                            if (!handshake) write(ListenMode.HELLO);
                            after(scoped, 200, ListenMode.FEATURES);
                            after(scoped, 400, ListenMode.SUBSCRIBE);
                            after(scoped, 650, Packets.REQUEST_KEYS);
                          } catch (IOException ignored) {
                          }
                      },
                      1750,
                      TimeUnit.MILLISECONDS);
              byte[] buf = new byte[4096];
              InputStream in = attempt.getInputStream();
              Packets stream = new Packets();
              int buffered = 0;
              boolean opening = true;
              for (int n; !closed && (n = in.read(buf, buffered, buf.length - buffered)) > 0; ) {
                n += buffered;
                buffered = 0;
                if (opening && buf[0] == 1 && n < 18) {
                  // The initial reply may span reads. Never treat a partial header as success.
                  buffered = n;
                  continue;
                }
                opening = false;
                if (n >= 18
                    && buf[0] == 1
                    && buf[1] == 0
                    && buf[2] == 4
                    && buf[3] == 0
                    && !usable) {
                  if (buf[4] != 0 || buf[5] != 0) throw new IOException("rejected");
                  if (!handshake && buf[6] == 1 && buf[7] == 0) {
                    handshake = true;
                    report(false, "耳机已握手，正在订阅电量和模式…");
                    // A protocol-level success suffices after subscription. Battery may arrive much
                    // later.
                    writer.schedule(
                        () -> {
                          if (socket == scoped) ready();
                        },
                        460,
                        TimeUnit.MILLISECONDS);
                  }
                  if (n == 18) continue;
                  n -= 18;
                  System.arraycopy(buf, 18, buf, 0, n);
                }
                stream.feed(
                    buf,
                    n,
                    frame -> {
                      receivedEvent = true;
                      ready();
                      int mode = ListenMode.echo(frame, frame.length);
                      if (mode != 0) {
                        acknowledge(mode);
                        report(
                            true, waiting == 0 ? "耳机已回读 · " + ListenMode.name(mode) : "正在确认新模式…");
                      }
                      main.post(
                          () -> {
                            if (!closed && !failed) update.packet(frame);
                          });
                    });
              }
            } catch (Exception | LinkageError ex) {
              Throwable t =
                  ex instanceof InvocationTargetException && ex.getCause() != null
                      ? ex.getCause()
                      : ex;
              error = " · " + t.getClass().getSimpleName();
            } finally {
              if (deadline != null) deadline.cancel(false);
              if (retry != null) retry.cancel(false);
              if (attempt != null)
                try {
                  attempt.close();
                } catch (IOException ignored) {
                }
              socket = null;
            }
          }
          fail(
              (exchanged
                      ? "耳机控制通道已断开"
                      : linked ? "已连接，但耳机未应答；请重连后重试" : built ? "控制通道连接失败" : "系统未开放经典蓝牙控制接口")
                  + error);
        });
  }

  void refreshBattery() {
    long t = SystemClock.elapsedRealtime();
    if (!closed && !failed && usable && t - lastRefresh >= 1500) {
      lastRefresh = t;
      after(socket, 0, ListenMode.SUBSCRIBE);
    }
  }

  private synchronized void ready() {
    if (!closed && !failed && !usable) {
      usable = true;
      exchanged = true;
      report(true, path + "已应答，可选择模式");
    }
  }

  synchronized void set(int mode) {
    if (!usable || failed || closed || waiting == mode) return;
    byte[] packet = ListenMode.command(mode);
    long id = ++commandNumber;
    waiting = mode;
    report(true, "等待耳机确认…");
    main.removeCallbacks(noEcho);
    main.postDelayed(noEcho, 4000);
    writer.schedule(
        () -> {
          if (closed || failed || id != commandNumber || waiting != mode) return;
          try {
            written = id;
            write(packet);
            writer.schedule(
                () -> {
                  if (!closed && !failed && id == commandNumber && waiting == mode)
                    try {
                      write(ListenMode.SUBSCRIBE);
                    } catch (IOException ignored) {
                    }
                },
                650,
                TimeUnit.MILLISECONDS);
          } catch (Exception ex) {
            fail("发送失败，请重新检测听音模式");
          }
        },
        135,
        TimeUnit.MILLISECONDS);
  }

  private void report(boolean available, String text) {
    main.post(
        () -> {
          if (!closed && !failed) update.show(available, text);
        });
  }

  private synchronized void fail(String reason) {
    if (closed || failed) return;
    failed = true;
    usable = false;
    drop();
    main.post(
        () -> {
          if (!closed) update.show(false, reason);
        });
  }

  private void drop() {

    main.removeCallbacks(noEcho);
    BluetoothSocket s = socket;
    if (s != null)
      try {
        s.close();
      } catch (IOException ignored) {
      }
  }

  public void close() {
    closed = true;
    usable = false;
    drop();
    reader.shutdownNow();
    writer.shutdownNow();
  }
}
