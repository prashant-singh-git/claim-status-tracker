export function ErrorBanner({ message }: { message: string }) {
  return (
    <div role="alert" className="banner">
      {message} We'll keep trying.
    </div>
  )
}
