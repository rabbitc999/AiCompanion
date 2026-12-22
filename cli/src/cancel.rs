//! 一轮对话的取消令牌。
//!
//! 为什么不用 `AbortHandle`：QQ 的 `/stop`、本地 API 的 `abort` 与 idle 回收都需要
//! 取消**正在进行的 turn**，而引擎内部同时在等 HTTP 流、工具循环与摘要请求；
//! 一个可克隆的令牌让 AI 请求、工具轮与摘要都能在 `select!` 里观察到同一个信号。

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use tokio::sync::Notify;

/// 取消标记：`cancel()` 幂等，可跨任务克隆。
#[derive(Clone, Default)]
pub struct CancelToken {
    inner: Arc<CancelInner>,
}

#[derive(Default)]
struct CancelInner {
    flag: AtomicBool,
    notify: Notify,
}

impl CancelToken {
    /// 新建一个未取消的令牌。
    pub fn new() -> Self {
        Self::default()
    }

    /// 触发取消（幂等，唤醒所有等待者）。
    pub fn cancel(&self) {
        self.inner.flag.store(true, Ordering::SeqCst);
        self.inner.notify.notify_waiters();
    }

    /// 是否已经取消。
    pub fn is_cancelled(&self) -> bool {
        self.inner.flag.load(Ordering::SeqCst)
    }

    /// 等待取消；已经取消时立即返回。
    pub async fn cancelled(&self) {
        if self.is_cancelled() {
            return;
        }
        // notify_waiters 不会保存许可，先注册再复查避免丢失唤醒。
        let notified = self.inner.notify.notified();
        tokio::pin!(notified);
        notified.as_mut().enable();
        if self.is_cancelled() {
            return;
        }
        notified.await;
    }
}

/// 被用户 / 调用方取消时返回的错误类型，服务层据此映射为 `CANCELLED`。
#[derive(Debug, Clone, Copy, thiserror::Error)]
#[error("cancelled")]
pub struct CancelledError;

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn cancel_is_idempotent_and_wakes() {
        let token = CancelToken::new();
        assert!(!token.is_cancelled());
        let t = token.clone();
        let handle = tokio::spawn(async move {
            t.cancelled().await;
            true
        });
        token.cancel();
        token.cancel();
        assert!(token.is_cancelled());
        assert!(handle.await.unwrap());
        token.cancelled().await;
    }
}
