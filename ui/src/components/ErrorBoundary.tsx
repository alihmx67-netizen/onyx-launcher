import { Component, type ErrorInfo, type ReactNode } from "react";

interface Props {
  children: ReactNode;
}
interface State {
  error: Error | null;
}

/** Prevents a blank/black screen: any page crash renders a recoverable message. */
export class ErrorBoundary extends Component<Props, State> {
  state: State = { error: null };

  static getDerivedStateFromError(error: Error): State {
    return { error };
  }

  componentDidCatch(error: Error, info: ErrorInfo): void {
    console.error("[ONYX] page crashed", error, info.componentStack);
  }

  render(): ReactNode {
    if (this.state.error) {
      return (
        <div className="page-crash" role="alert">
          <h3>تعذّر عرض هذه الصفحة / This page failed to render</h3>
          <p className="mono">{this.state.error.message}</p>
          <div className="row">
            <button className="btn btn-primary" onClick={() => this.setState({ error: null })}>
              إعادة المحاولة / Retry
            </button>
            <button className="btn" onClick={() => window.location.assign("#/home")}>
              الرئيسية / Home
            </button>
          </div>
        </div>
      );
    }
    return this.props.children;
  }
}
