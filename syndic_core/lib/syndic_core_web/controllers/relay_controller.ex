defmodule SyndicCoreWeb.RelayController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Relay
  alias SyndicCoreWeb.ErrorJSON

  def index(conn, %{"circle_id" => circle_id}) do
    case Relay.list_pending_messages(conn.assigns.current_user, circle_id) do
      {:ok, messages} ->
        json(conn, %{
          messages:
            Enum.map(messages, fn m ->
              %{
                id: m.id,
                circle_id: m.circle_id,
                sender_id: m.sender_id,
                kind: m.kind,
                body: m.body,
                metadata: m.metadata,
                delivered_at: m.delivered_at,
                read_at: m.read_at,
                expires_at: m.expires_at,
                inserted_at: m.inserted_at
              }
            end)
        })

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def send_message(conn, %{"circle_id" => circle_id} = params) do
    case Relay.send_message(conn.assigns.current_user, circle_id, params) do
      {:ok, msg} ->
        conn
        |> put_status(:created)
        |> json(%{
          message: %{
            id: msg.id,
            circle_id: msg.circle_id,
            sender_id: msg.sender_id,
            kind: msg.kind,
            body: msg.body,
            metadata: msg.metadata,
            expires_at: msg.expires_at,
            inserted_at: msg.inserted_at
          }
        })

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})

      {:error, %Ecto.Changeset{} = changeset} ->
        conn |> put_status(:unprocessable_entity) |> json(%{errors: ErrorJSON.translate_errors(changeset)})
    end
  end

  def ping(conn, %{"circle_id" => circle_id}) do
    case Relay.dispatch_ping(conn.assigns.current_user, circle_id) do
      {:ok, msg} ->
        conn
        |> put_status(:created)
        |> json(%{
          ping: %{
            id: msg.id,
            circle_id: msg.circle_id,
            sender_id: msg.sender_id,
            body: msg.body,
            inserted_at: msg.inserted_at
          }
        })

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def ack(conn, %{"message_id" => message_id} = params) do
    ack_type = Map.get(params, "ack_type", "delivered")

    case Relay.ack_message(conn.assigns.current_user, message_id, ack_type) do
      {:ok, msg} ->
        json(conn, %{
          message: %{
            id: msg.id,
            delivered_at: msg.delivered_at,
            read_at: msg.read_at
          }
        })

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "message_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def delete(conn, %{"message_id" => message_id}) do
    case Relay.delete_message(conn.assigns.current_user, message_id) do
      {:ok, _msg} ->
        json(conn, %{success: true})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "message_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end
end
