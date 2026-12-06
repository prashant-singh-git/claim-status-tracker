interface Props {
  message: string
  onRetry?: () => void
}

/** A problem the user can see and act on. role="alert" so screen readers announce it. */
export function ErrorBanner({ message, onRetry }: Props) {
  return (
    <div role="alert" className="banner banner-error">
      <span>{message}</span>
      {onRetry && (
        <button type="button" onClick={onRetry}>
          Try again
        </button>
      )}
    </div>
  )
}
