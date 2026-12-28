defmodule SyndicCore.Consumers.FeedProjectionConsumer do
  @moduledoc """
  Feed Projection Consumer: materializes private feed_projections for author & accepted contacts.
  """

  use GenServer
  @behaviour SyndicCore.Events.Consumer

  alias SyndicCore.Repo
  alias SyndicCore.Pin
  alias SyndicCore.Feed.Projection
  alias SyndicCore.Events.{Bus, Consumer, Envelope, Types}

  @consumer_name "feed_projection_consumer"

  def start_link(opts \\ []) do
    GenServer.start_link(__MODULE__, opts, name: __MODULE__)
  end

  @impl true
  def init(_opts) do
    Bus.subscribe(Types.feed_published())
    {:ok, %{}}
  end

  @impl true
  def handle_info({:domain_event, %Envelope{} = envelope}, state) do
    Consumer.process_idempotently(@consumer_name, envelope, &handle_event/1)
    {:noreply, state}
  end

  @impl SyndicCore.Events.Consumer
  def handle_event(%Envelope{payload: payload}) do
    author_id = payload[:author_id] || payload["author_id"]
    viewer_ids = [author_id | Pin.accepted_contact_ids(author_id)] |> Enum.uniq()
    now = DateTime.utc_now()

    published_at =
      case payload[:published_at] || payload["published_at"] do
        %DateTime{} = dt -> dt
        str when is_binary(str) -> DateTime.from_iso8601(str) |> elem(1)
        _ -> now
      end

    entries =
      Enum.map(viewer_ids, fn viewer_id ->
        %{
          id: Ecto.UUID.generate(),
          viewer_id: viewer_id,
          post_id: payload[:post_id] || payload["post_id"],
          author_id: author_id,
          author_pin: payload[:author_pin] || payload["author_pin"],
          author_display_name: payload[:author_display_name] || payload["author_display_name"],
          content: payload[:content] || payload["content"],
          media_url: payload[:media_url] || payload["media_url"],
          media_type: payload[:media_type] || payload["media_type"],
          location: payload[:location] || payload["location"],
          mentions: payload[:mentions] || payload["mentions"] || [],
          published_at: published_at,
          inserted_at: now,
          updated_at: now
        }
      end)

    Repo.insert_all(Projection, entries, on_conflict: :nothing)
    :ok
  end
end
